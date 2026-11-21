// commbench measures a real SP HTTP -> MQTT -> simulated EXECUTING receipt path.
// It does not execute device business actions or validate a production broker.
package main

import (
	"bytes"
	"encoding/json"
	"flag"
	"fmt"
	"io"
	"net/http"
	"os"
	"sort"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	mqtt "github.com/eclipse/paho.mqtt.golang"
)

type device struct {
	ID    string `json:"id"`
	SN    string `json:"sn"`
	Token string `json:"token"`
}
type fixture struct {
	School  string   `json:"school"`
	Devices []device `json:"devices"`
}
type observation struct {
	Received  int64
	Duplicate bool
}
type api struct {
	base, token string
	http        *http.Client
}

func (a *api) call(method, path string, body, out any) error {
	var data []byte
	if body != nil {
		var err error
		data, err = json.Marshal(body)
		if err != nil {
			return err
		}
	}
	req, err := http.NewRequest(method, a.base+path, bytes.NewReader(data))
	if err != nil {
		return err
	}
	req.Header.Set("Content-Type", "application/json")
	if a.token != "" {
		req.Header.Set("Authorization", "Bearer "+a.token)
	}
	resp, err := a.http.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode >= 300 {
		return fmt.Errorf("%s %s returned %d", method, path, resp.StatusCode)
	}
	if out != nil {
		return json.NewDecoder(io.LimitReader(resp.Body, 16<<20)).Decode(out)
	}
	return nil
}
func check(err error) {
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}
func await(token mqtt.Token) error {
	if !token.WaitTimeout(20 * time.Second) {
		return fmt.Errorf("MQTT timeout")
	}
	return token.Error()
}
func percentile(values []float64, q float64) float64 {
	if len(values) == 0 {
		return 0
	}
	sort.Float64s(values)
	n := int(float64(len(values)-1) * q)
	return values[n]
}
func writeJSON(path string, v any) error {
	data, err := json.MarshalIndent(v, "", "  ")
	if err != nil {
		return err
	}
	return os.WriteFile(path, data, 0600)
}
func main() {
	mode := flag.String("mode", "run", "prepare or run")
	base := flag.String("base", "http://127.0.0.1:18091", "isolated SP HTTP URL")
	broker := flag.String("broker", "tcp://127.0.0.1:18884", "test MQTT broker")
	user := flag.String("user", "benchadmin", "test administrator")
	passwordFile := flag.String("password-file", "", "administrator password file")
	fixturePath := flag.String("fixture", "", "private device fixture JSON")
	output := flag.String("output", "benchmark.json", "result path without credentials")
	count := flag.Int("devices", 100, "connected simulated devices")
	rounds := flag.Int("rounds", 3, "measurement rounds after one warmup")
	connectConcurrency := flag.Int("connect-concurrency", 1, "maximum simultaneous MQTT connection attempts")
	reconnectBurst := flag.Bool("reconnect-burst", false, "disconnect all fixtures and reconnect before sending commands")
	school := flag.String("school", "demo", "deployment school code")
	flag.Parse()
	if *count < 1 || *count > 10000 || *rounds < 1 || *rounds > 100 || *connectConcurrency < 1 || *connectConcurrency > 1000 {
		check(fmt.Errorf("invalid device/round count"))
	}
	pass, err := os.ReadFile(*passwordFile)
	check(err)
	a := api{base: strings.TrimRight(*base, "/"), http: &http.Client{Timeout: 30 * time.Second}}
	var login struct {
		AccessToken string `json:"accessToken"`
	}
	check(a.call("POST", "/api/v1/auth/login", map[string]string{"username": *user, "password": strings.TrimSpace(string(pass))}, &login))
	a.token = login.AccessToken
	if *mode == "prepare" {
		f := fixture{School: *school}
		prefix := fmt.Sprintf("CB-%d", time.Now().UnixMilli())
		for i := 0; i < *count; i++ {
			sn := fmt.Sprintf("%s-%04d", prefix, i)
			var code struct {
				ActivationCode string `json:"activationCode"`
			}
			check(a.call("POST", "/api/v1/admin/activation-codes", map[string]int{"validMinutes": 60}, &code))
			var creds struct {
				MqttToken string `json:"mqttToken"`
			}
			check(a.call("POST", "/api/v1/devices/activate", map[string]string{"sn": sn, "schoolCode": *school, "activationCode": code.ActivationCode, "protocolVersion": "0.1", "agentVersion": "0.1.0"}, &creds))
			f.Devices = append(f.Devices, device{SN: sn, Token: creds.MqttToken})
		}
		ids := map[string]string{}
		for offset := 0; ; offset += 100 {
			var page []struct {
				ID string `json:"id"`
				SN string `json:"sn"`
			}
			check(a.call("GET", fmt.Sprintf("/api/v1/devices?offset=%d&limit=100", offset), nil, &page))
			for _, d := range page {
				ids[d.SN] = d.ID
			}
			if len(page) < 100 {
				break
			}
		}
		for i := range f.Devices {
			f.Devices[i].ID = ids[f.Devices[i].SN]
			if f.Devices[i].ID == "" {
				check(fmt.Errorf("missing device ID"))
			}
		}
		check(writeJSON(*fixturePath, f))
		fmt.Printf("Prepared %d devices; private credentials saved to fixture.\n", len(f.Devices))
		return
	}
	var f fixture
	raw, err := os.ReadFile(*fixturePath)
	check(err)
	check(json.Unmarshal(raw, &f))
	if len(f.Devices) < *count {
		check(fmt.Errorf("fixture too small"))
	}
	f.Devices = f.Devices[:*count]
	var observations sync.Map
	var duplicateCount atomic.Int64
	var simulatedReceipts sync.Map
	clients := make([]mqtt.Client, *count)
	defer func() {
		for _, c := range clients {
			if c != nil {
				c.Disconnect(250)
			}
		}
	}()
	var connectGroup sync.WaitGroup
	connectErrors := make(chan error, *count)
	connectSlots := make(chan struct{}, *connectConcurrency)
	connectStarted := time.Now()
	for index, d := range f.Devices {
		index, d := index, d
		connectSlots <- struct{}{}
		connectGroup.Add(1)
		go func() {
			defer connectGroup.Done()
			defer func() { <-connectSlots }()
			opts := mqtt.NewClientOptions().AddBroker(*broker).SetClientID(d.SN).SetUsername(d.SN).SetPassword(d.Token).SetCleanSession(true).SetKeepAlive(30 * time.Second).SetOrderMatters(true)
			c := mqtt.NewClient(opts)
			clients[index] = c
			if err := await(c.Connect()); err != nil {
				connectErrors <- err
				return
			}
			err := await(c.Subscribe("classaegis/"+f.School+"/"+d.SN+"/cmd/down", 1, func(c mqtt.Client, m mqtt.Message) {
				var command struct {
					MsgID string `json:"msgId"`
				}
				if json.Unmarshal(m.Payload(), &command) != nil {
					return
				}
				now := time.Now().UnixMilli()
				_, loaded := observations.LoadOrStore(command.MsgID, observation{Received: now})
				if loaded {
					duplicateCount.Add(1)
				}
				if _, loaded := simulatedReceipts.LoadOrStore(command.MsgID, true); loaded {
					return
				}
				for _, status := range []string{"EXECUTING", "SUCCESS"} {
					receipt, _ := json.Marshal(map[string]any{"msgId": command.MsgID, "status": status, "result": map[string]int{"count": 1}, "ts": time.Now().UnixMilli()})
					c.Publish("classaegis/"+f.School+"/"+d.SN+"/cmd/up", 1, false, receipt)
				}
			}))
			if err != nil {
				connectErrors <- err
			}
		}()
	}
	connectGroup.Wait()
	if len(connectErrors) > 0 {
		check(<-connectErrors)
	}
	if *reconnectBurst {
		for _, c := range clients {
			c.Disconnect(250)
		}
		for index, c := range clients {
			index, c := index, c
			connectSlots <- struct{}{}
			connectGroup.Add(1)
			go func() {
				defer connectGroup.Done()
				defer func() { <-connectSlots }()
				if err := await(c.Connect()); err != nil {
					connectErrors <- err
					return
				}
				if err := await(c.Subscribe("classaegis/"+f.School+"/"+f.Devices[index].SN+"/cmd/down", 1, nil)); err != nil {
					connectErrors <- err
				}
			}()
		}
		connectGroup.Wait()
		if len(connectErrors) > 0 {
			check(<-connectErrors)
		}
	}
	connectSetupMs := time.Since(connectStarted).Milliseconds()
	var delivery, claim []float64
	submitted, completed := 0, 0
	started := time.Now()
	for round := 0; round <= *rounds; round++ {
		type target struct {
			ID    string `json:"id"`
			MsgID string `json:"msgId"`
		}
		type task struct {
			TaskID  string   `json:"taskId"`
			Targets []target `json:"targets"`
		}
		starts := map[string]int64{}
		tasks := []task{}
		for offset := 0; offset < *count; offset += 100 {
			end := offset + 100
			if end > *count {
				end = *count
			}
			ids := []string{}
			for _, d := range f.Devices[offset:end] {
				ids = append(ids, d.ID)
			}
			now := time.Now().UnixMilli()
			var t task
			check(a.call("POST", "/api/v1/commands", map[string]any{"deviceIds": ids, "type": "DEVICE_INFO", "payload": map[string]any{}, "expiresAt": now + 600000}, &t))
			for _, v := range t.Targets {
				starts[v.ID] = now
			}
			tasks = append(tasks, t)
		}
		for _, t := range tasks {
			deadline := time.Now().Add(90 * time.Second)
			for {
				var detail struct {
					Targets []struct {
						ID          string `json:"id"`
						MsgID       string `json:"msg_id"`
						Status      string `json:"status"`
						ExecutingAt *int64 `json:"executing_at"`
					} `json:"targets"`
				}
				check(a.call("GET", "/api/v1/commands/"+t.TaskID, nil, &detail))
				allDone := true
				for _, v := range detail.Targets {
					if v.Status != "SUCCESS" {
						allDone = false
					}
				}
				if allDone || time.Now().After(deadline) {
					if round > 0 {
						for _, v := range detail.Targets {
							submitted++
							if v.Status == "SUCCESS" {
								completed++
							}
							if v.ExecutingAt != nil {
								claim = append(claim, float64(*v.ExecutingAt-starts[v.ID]))
							}
							if observed, ok := observations.Load(v.MsgID); ok {
								delivery = append(delivery, float64(observed.(observation).Received-starts[v.ID]))
							}
						}
					}
					if !allDone {
						check(fmt.Errorf("task did not complete within 90s"))
					}
					break
				}
				time.Sleep(20 * time.Millisecond)
			}
		}
	}
	result := map[string]any{"devices": *count, "rounds": *rounds, "submitted": submitted, "completed": completed, "duplicates": duplicateCount.Load(), "mqttConnections": len(clients), "elapsedSeconds": time.Since(started).Seconds(), "deliveryP50Ms": percentile(delivery, .50), "deliveryP95Ms": percentile(delivery, .95), "deliveryP99Ms": percentile(delivery, .99), "claimPersistedP50Ms": percentile(claim, .50), "claimPersistedP95Ms": percentile(claim, .95), "claimPersistedP99Ms": percentile(claim, .99), "scope": "loopback HTTP + MQTT + MySQL; simulated safe command receipts; no real device actions; online state seeded as test fixture; one warmup excluded from percentiles", "recordedAt": time.Now().Format(time.RFC3339)}
	result["connectConcurrency"] = *connectConcurrency
	result["reconnectBurst"] = *reconnectBurst
	result["connectSetupMs"] = connectSetupMs
	check(writeJSON(*output, result))
	encoded, _ := json.Marshal(result)
	fmt.Println(string(encoded))
}
