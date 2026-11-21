package io.github.classaegis.server.cloud;

import io.github.classaegis.server.SpProperties;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.common.Db;
import io.github.classaegis.server.common.Json;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.*;

/** WSS 只通知队列变更，命令仍经过 HTTPS 持久化拉取/ACK。连接代次隔离迟到回调。 */
@Component
public class CloudNotifications {
    private final SpProperties props; private final CloudClient client; private final CloudCoordinator coordinator;
    private final Db db; private final Secrets secrets; private final Json json; private final boolean enabled;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    private WebSocket socket;
    private String token="",state="DISABLED";
    private long nextConnect,lastFrame,lastPing,epoch;
    private int attempts;
    private boolean stopped,connecting;
    public CloudNotifications(SpProperties props,CloudClient client,CloudCoordinator coordinator,Db db,Secrets secrets,Json json,
                              @Value("${sp.cloud.notifications.enabled:true}") boolean enabled) {
        this.props=props; this.client=client; this.coordinator=coordinator; this.db=db; this.secrets=secrets; this.json=json; this.enabled=enabled;
    }
    @Scheduled(initialDelay=10000,fixedDelay=1000,scheduler="cloudNotifyScheduler")
    public synchronized void maintain() {
        if(stopped || !enabled || !props.cloud().enabled()) return;
        try {
            var b=db.one("SELECT * FROM cloud_binding WHERE id=1");
            if(b==null || b.get("sp_id")==null || b.get("credentials_cipher")==null || !Boolean.TRUE.equals(b.get("notifications_supported")) || "BLOCKED".equals(Db.str(b,"connection_state"))) {
                disconnect(); state="POLLING_ONLY"; return;
            }
            String currentToken=json.read(secrets.decrypt(Db.str(b,"credentials_cipher"))).path("accessToken").asText();
            if((socket!=null || connecting) && !token.equals(currentToken)) { disconnect(); nextConnect=0; }
            if(socket!=null) {
                if(Db.now()-lastFrame>45000) failed(epoch);
                else if(Db.now()-lastPing>15000) {
                    lastPing=Db.now(); long expectedEpoch=epoch;
                    socket.sendPing(ByteBuffer.wrap(new byte[]{1})).exceptionally(e->{ failed(expectedEpoch); return null; });
                }
                return;
            }
            if(Db.now()<nextConnect || connecting) return;
            connecting=true; token=currentToken;
            long expectedEpoch=++epoch; String spId=Db.str(b,"sp_id"),base=client.baseUrl();
            String ws=(base.startsWith("https:")?"wss:"+base.substring(6):"ws:"+base.substring(5))+"/sps/"+spId+"/commands/notifications";
            state="CONNECTING";
            http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(3)).header("Authorization","Bearer "+token)
                .header("X-Ocm-Sp-Id",spId).header("X-Ocm-Protocol","0.2")
                .buildAsync(URI.create(ws),new Listener(spId,expectedEpoch)).whenComplete((connected,error)->{
                    synchronized(CloudNotifications.this) {
                        if(stopped || expectedEpoch!=epoch) { if(connected!=null) connected.abort(); return; }
                        connecting=false;
                        if(error!=null) failed(expectedEpoch);
                        else { socket=connected; lastFrame=lastPing=Db.now(); attempts=0; state="CONNECTED"; coordinator.requestPoll(); }
                    }
                });
        } catch(Exception e) { failed(epoch); }
    }
    private synchronized void failed(long expectedEpoch) {
        if(stopped || expectedEpoch!=epoch) return;
        disconnect(); state="RETRYING"; nextConnect=Db.now()+CloudClient.backoff(attempts++,0);
    }
    private void disconnect() {
        epoch++; connecting=false;
        var old=socket; socket=null; if(old!=null) old.abort();
    }
    public synchronized Map<String,Object> status() {
        return Map.of("enabled",enabled && props.cloud().enabled(),"state",state,"lastFrameAt",lastFrame,"nextConnectAt",nextConnect);
    }
    @PreDestroy public synchronized void close() { stopped=true; disconnect(); state="CLOSED"; }
    private final class Listener implements WebSocket.Listener {
        private final String expectedSp; private final long expectedEpoch; private final StringBuilder message=new StringBuilder();
        private Listener(String expectedSp,long expectedEpoch) { this.expectedSp=expectedSp; this.expectedEpoch=expectedEpoch; }
        @Override public void onOpen(WebSocket ws) { ws.request(1); }
        @Override public CompletionStage<?> onText(WebSocket ws,CharSequence data,boolean last) {
            synchronized(CloudNotifications.this) {
                if(stopped || expectedEpoch!=epoch) { ws.abort(); return CompletableFuture.completedFuture(null); }
                if(message.length()+data.length()>4096) { ws.abort(); failed(expectedEpoch); return CompletableFuture.completedFuture(null); }
                message.append(data);
                if(last) {
                    try {
                        var event=json.read(message.toString());
                        if("commands.available".equals(event.path("type").asText()) && expectedSp.equals(event.path("spId").asText())) {
                            lastFrame=Db.now(); coordinator.requestPoll();
                        }
                    } catch(IllegalArgumentException ignored) {} finally { message.setLength(0); }
                }
            }
            ws.request(1); return CompletableFuture.completedFuture(null);
        }
        @Override public CompletionStage<?> onPing(WebSocket ws,ByteBuffer payload) {
            synchronized(CloudNotifications.this) { if(expectedEpoch==epoch) lastFrame=Db.now(); }
            ws.request(1); return ws.sendPong(payload);
        }
        @Override public CompletionStage<?> onPong(WebSocket ws,ByteBuffer payload) {
            synchronized(CloudNotifications.this) { if(expectedEpoch==epoch) lastFrame=Db.now(); }
            ws.request(1); return CompletableFuture.completedFuture(null);
        }
        @Override public CompletionStage<?> onClose(WebSocket ws,int code,String reason) { failed(expectedEpoch); return CompletableFuture.completedFuture(null); }
        @Override public void onError(WebSocket ws,Throwable error) { failed(expectedEpoch); }
    }
}