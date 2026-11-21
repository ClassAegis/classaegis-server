package io.github.classaegis.server.mqtt;

import io.github.classaegis.server.SpProperties;
import io.github.classaegis.server.auth.SchoolContext;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.command.DispatchSignal;
import io.github.classaegis.server.common.Json;
import io.github.classaegis.server.device.DeviceService;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class MqttGateway implements MqttCallbackExtended {
    private static final Logger LOG=LoggerFactory.getLogger(MqttGateway.class);
    private final SpProperties props; private final SchoolContext school; private final Secrets secrets;
    private final DeviceService devices; private final CommandService commands; private final Json json; private final DispatchSignal dispatch;
    private final AtomicBoolean connecting=new AtomicBoolean(); private final AtomicLong generation=new AtomicLong();
    private final ThreadPoolExecutor[] inbound=new ThreadPoolExecutor[16];
    private volatile MqttAsyncClient client;
    private volatile boolean subscribed,stopped,reconnecting;
    public MqttGateway(SpProperties props,SchoolContext school,Secrets secrets,DeviceService devices,CommandService commands,Json json,DispatchSignal dispatch) {
        this.props=props; this.school=school; this.secrets=secrets; this.devices=devices; this.commands=commands; this.json=json; this.dispatch=dispatch;
        for(int i=0;i<inbound.length;i++) inbound[i]=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(256),Thread.ofVirtual().name("mqtt-in-"+i+"-",0).factory());
    }
    @Scheduled(initialDelay=1000,fixedDelay=5000)
    public synchronized void connect() {
        if(stopped || reconnecting || !props.mqtt().enabled() || connected() || !connecting.compareAndSet(false,true)) return;
        try {
            if(client==null) { client=new MqttAsyncClient(props.mqtt().uri(),"sp-"+school.code(),new MemoryPersistence()); client.setCallback(this); client.setManualAcks(true); }
            if(client.isConnected()) { connecting.set(false); subscribe(); return; }
            var options=new MqttConnectOptions(); options.setUserName(props.mqtt().username()); options.setPassword(secrets.brokerKey().toCharArray());
            options.setCleanSession(false); options.setConnectionTimeout(3); options.setKeepAliveInterval(30); options.setMaxInflight(1024); options.setHttpsHostnameVerificationEnabled(true);
            if(props.mqtt().uri().startsWith("ssl://") && !props.mqtt().trustStore().isBlank()) {
                var ssl=new java.util.Properties(); ssl.setProperty("com.ibm.ssl.trustStore",props.mqtt().trustStore()); ssl.setProperty("com.ibm.ssl.trustStorePassword",props.mqtt().trustStorePassword()); options.setSSLProperties(ssl);
            }
            client.connect(options,null,new IMqttActionListener() {
                @Override public void onSuccess(IMqttToken token) { connecting.set(false); }
                @Override public void onFailure(IMqttToken token,Throwable error) { connecting.set(false); LOG.warn("MQTT connection unavailable ({})",error.getClass().getSimpleName()); }
            });
        } catch(Exception e) { connecting.set(false); LOG.warn("MQTT connection unavailable ({})",e.getClass().getSimpleName()); }
    }
    @Override public void connectComplete(boolean reconnect,String uri) { generation.incrementAndGet(); subscribe(); }
    private void subscribe() {
        long epoch=generation.get();
        try {
            client.subscribe(new String[]{base()+"+/cmd/up",base()+"+/hb",base()+"+/lwt"},new int[]{1,0,1},null,new IMqttActionListener() {
                @Override public void onSuccess(IMqttToken token) { if(!stopped && epoch==generation.get()) { subscribed=true; dispatch.afterCommit(); } }
                @Override public void onFailure(IMqttToken token,Throwable error) { if(epoch==generation.get()) subscribed=false; LOG.warn("MQTT subscription failed"); }
            });
        } catch(Exception e) { subscribed=false; }
    }
    private String base() { return "classaegis/"+school.code()+"/"; }
    public boolean connected() { var c=client; return !stopped && subscribed && c!=null && c.isConnected(); }
    public CompletableFuture<Void> publishAsync(String sn,String wire) {
        var future=new CompletableFuture<Void>(); var c=client;
        if(!connected()) return CompletableFuture.failedFuture(new IllegalStateException("MQTT not connected"));
        try { c.publish(base()+sn+"/cmd/down",wire.getBytes(StandardCharsets.UTF_8),1,false,null,new IMqttActionListener() {
            @Override public void onSuccess(IMqttToken token) { future.complete(null); }
            @Override public void onFailure(IMqttToken token,Throwable error) { future.completeExceptionally(error); }
        }); } catch(Exception e) { future.completeExceptionally(e); }
        return future;
    }
    @Override public void messageArrived(String topic,MqttMessage message) throws Exception {
        var c=client; long epoch=generation.get();
        if(message.getPayload().length>262144 || !topic.startsWith(base())) { complete(c,epoch,message); return; }
        String[] parts=topic.substring(base().length()).split("/");
        if(parts.length<2) { complete(c,epoch,message); return; }
        try {
            inbound[Math.floorMod(parts[0].hashCode(),inbound.length)].execute(()->{
                if(epoch!=generation.get() || stopped) return;
                try {
                    var body=json.read(new String(message.getPayload(),StandardCharsets.UTF_8));
                    if(parts.length==3 && parts[1].equals("cmd") && parts[2].equals("up")) commands.receipt(parts[0],body);
                    else if(parts.length==2 && parts[1].equals("hb")) devices.heartbeat(parts[0],body);
                    else if(parts.length==2 && parts[1].equals("lwt")) devices.offline(parts[0],true);
                    complete(c,epoch,message);
                } catch(io.github.classaegis.server.common.ApiException | IllegalArgumentException e) { LOG.warn("Rejected invalid MQTT message ({})",e.getClass().getSimpleName()); complete(c,epoch,message); }
                catch(Exception e) { LOG.warn("MQTT persistence failed ({})",e.getClass().getSimpleName()); reconnect(c,epoch); }
            });
        } catch(RejectedExecutionException e) { if(message.getQos()>0) reconnect(c,epoch); }
    }
    private void complete(MqttAsyncClient c,long epoch,MqttMessage message) {
        if(c==client && epoch==generation.get() && c.isConnected()) try { c.messageArrivedComplete(message.getId(),message.getQos()); } catch(MqttException ignored) {}
    }
    private synchronized void reconnect(MqttAsyncClient c,long epoch) {
        if(!reconnecting && c==client && epoch==generation.get()) {
            reconnecting=true; subscribed=false; generation.incrementAndGet();
            Thread.startVirtualThread(()->{ try { c.disconnectForcibly(0,0,false); } catch(Exception ignored) {} finally { reconnecting=false; } });
        }
    }
    @Override public void connectionLost(Throwable cause) { subscribed=false; connecting.set(false); generation.incrementAndGet(); LOG.warn("MQTT connection lost"); }
    @Override public void deliveryComplete(IMqttDeliveryToken token) {}
    @PreDestroy public synchronized void stop() {
        stopped=true; for(var queue:inbound) queue.shutdown();
        for(var queue:inbound) try { queue.awaitTermination(2,TimeUnit.SECONDS); } catch(InterruptedException e) { Thread.currentThread().interrupt(); }
        if(client!=null) try { if(client.isConnected()) client.disconnect().waitForCompletion(3000); client.close(true); } catch(Exception ignored) {}
    }
}
