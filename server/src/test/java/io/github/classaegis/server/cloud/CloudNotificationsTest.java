package io.github.classaegis.server.cloud;

import io.github.classaegis.server.SpProperties;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.common.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

/** 实际环回 WebSocket 握手及帧，不替代生产 WSS/TLS 验收。 */
class CloudNotificationsTest {
    @Test void negotiatesNotificationsRejectsForeignAndOversizedEventsAndReauthenticates() throws Exception {
        try(var server=new NotificationServer()) {
            var props=new SpProperties("demo","Demo",null,null,null,null,new SpProperties.Cloud(true,"http://127.0.0.1:"+server.port(),"code",30000,1000,300000,30000,true));
            var json=new Json(new ObjectMapper()); var client=new CloudClient(props,json); var coordinator=mock(CloudCoordinator.class);
            var db=mock(Db.class); var secrets=mock(Secrets.class);
            var binding=new AtomicReference<Map<String,Object>>(Map.of("sp_id","sp-1","credentials_cipher","a","notifications_supported",false,"connection_state","ONLINE"));
            when(db.one(anyString())).thenAnswer(c->binding.get());
            when(secrets.decrypt("a")).thenReturn("{\"accessToken\":\"access-a\"}"); when(secrets.decrypt("b")).thenReturn("{\"accessToken\":\"access-b\"}");
            var notifications=new CloudNotifications(props,client,coordinator,db,secrets,json,true);
            try {
                notifications.maintain(); assertThat(notifications.status().get("state")).isEqualTo("POLLING_ONLY"); assertThat(server.connections).isEmpty();
                binding.set(Map.of("sp_id","sp-1","credentials_cipher","a","notifications_supported",true,"connection_state","ONLINE")); notifications.maintain();
                await().atMost(Duration.ofSeconds(5)).untilAsserted(()->assertThat(notifications.status().get("state")).isEqualTo("CONNECTED"));
                assertThat(server.connections.getFirst().headers().get("authorization")).isEqualTo("Bearer access-a");
                assertThat(server.connections.getFirst().requestLine()).isEqualTo("GET /sps/sp-1/commands/notifications HTTP/1.1");
                server.connections.getFirst().text("{\"type\":\"commands.available\",\"spId\":\"other\"}");
                server.connections.getFirst().text("{\"type\":\"commands.available\",\"spId\":\"sp-1\"}");
                await().atMost(Duration.ofSeconds(3)).untilAsserted(()->verify(coordinator,times(2)).requestPoll());
                server.connections.getFirst().text("x".repeat(4097));
                await().atMost(Duration.ofSeconds(3)).untilAsserted(()->assertThat(notifications.status().get("state")).isEqualTo("RETRYING"));
                await().atMost(Duration.ofSeconds(5)).untilAsserted(()->{ notifications.maintain(); assertThat(notifications.status().get("state")).isEqualTo("CONNECTED"); });
                assertThat(server.connections).hasSize(2);
                binding.set(Map.of("sp_id","sp-1","credentials_cipher","b","notifications_supported",true,"connection_state","ONLINE")); notifications.maintain();
                await().atMost(Duration.ofSeconds(5)).untilAsserted(()->assertThat(server.connections).hasSize(3));
                await().atMost(Duration.ofSeconds(3)).untilAsserted(()->assertThat(notifications.status().get("state")).isEqualTo("CONNECTED"));
                assertThat(server.connections.get(2).headers().get("authorization")).isEqualTo("Bearer access-b");
                // 旧 socket 的 close/error 回调不能关闭新连接。
                server.connections.get(2).text("{\"type\":\"commands.available\",\"spId\":\"sp-1\"}");
                await().atMost(Duration.ofSeconds(3)).untilAsserted(()->verify(coordinator,times(5)).requestPoll());
            } finally { notifications.close(); }
            notifications.maintain(); assertThat(notifications.status().get("state")).isEqualTo("CLOSED");
        }
    }
    private static final class NotificationServer implements AutoCloseable {
        final ServerSocket listener; final ExecutorService threads=Executors.newVirtualThreadPerTaskExecutor();
        final CopyOnWriteArrayList<Connection> connections=new CopyOnWriteArrayList<>();
        NotificationServer() throws IOException {
            listener=new ServerSocket(0,10,InetAddress.getByName("127.0.0.1"));
            threads.submit(()->{ while(!listener.isClosed()) try { var socket=listener.accept(); threads.submit(()->handshake(socket)); } catch(IOException e) { return; } });
        }
        int port() { return listener.getLocalPort(); }
        void handshake(Socket socket) {
            try(socket) {
                socket.setSoTimeout(5000); var input=socket.getInputStream(); var raw=new ByteArrayOutputStream();
                while(raw.size()<8192) { int value=input.read(); if(value<0) return; raw.write(value); if(raw.toString(StandardCharsets.US_ASCII).endsWith("\r\n\r\n")) break; }
                String[] lines=raw.toString(StandardCharsets.US_ASCII).split("\r\n"); var headers=new HashMap<String,String>();
                for(int i=1;i<lines.length;i++) { int colon=lines[i].indexOf(':'); if(colon>0) headers.put(lines[i].substring(0,colon).toLowerCase(Locale.ROOT),lines[i].substring(colon+1).trim()); }
                String accept=Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((headers.get("sec-websocket-key")+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
                var output=socket.getOutputStream(); output.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "+accept+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII)); output.flush();
                connections.add(new Connection(socket,lines[0],headers));
                while(input.read()!=-1) { /* 本测试在 5 秒内完成，不发送客户端 ping。 */ }
            } catch(Exception ignored) { /* 客户端 abort 是测试预期。 */ }
        }
        @Override public void close() throws IOException {
            listener.close(); for(var connection:connections) connection.socket().close(); threads.shutdownNow();
        }
    }
    private record Connection(Socket socket,String requestLine,Map<String,String> headers) {
        void text(String text) throws IOException {
            byte[] data=text.getBytes(StandardCharsets.UTF_8); var out=socket.getOutputStream();
            out.write(0x81); if(data.length<126) out.write(data.length); else { out.write(126); out.write(data.length>>8); out.write(data.length&255); }
            out.write(data); out.flush();
        }
    }
}
