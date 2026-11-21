package io.github.classaegis.server.cloud;

import tools.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.github.classaegis.server.SpProperties;
import io.github.classaegis.server.common.Json;
import org.junit.jupiter.api.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;

class CloudClientTest {
    HttpServer server;
    @AfterEach void close() { if(server!=null) server.stop(0); }
    private CloudClient client(String base,boolean testHttp) {
        return new CloudClient(new SpProperties("demo","Demo",null,null,null,null,new SpProperties.Cloud(true,base,"code",30000,1000,300000,30000,testHttp)),new Json(new ObjectMapper()));
    }
    @Test void sendsStableRequestIdentityAndParsesRetryAfter() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var received=new AtomicReference<String>();
        server.createContext("/api/sps/sp-1/heartbeat",e->{
            received.set(e.getRequestHeaders().getFirst("X-Ocm-Request-Id")+"|"+e.getRequestHeaders().getFirst("X-Ocm-Protocol")+"|"+new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            e.getResponseHeaders().add("Retry-After","7"); byte[] body="{\"code\":\"E_RATE_LIMITED\"}".getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(429,body.length); e.getResponseBody().write(body); e.close();
        }); server.start();
        var c=client("http://127.0.0.1:"+server.getAddress().getPort()+"/api",true);
        for(int i=0;i<2;i++) assertThatThrownBy(()->c.request("POST","/sps/sp-1/heartbeat","sp-1","test-token","request-1","{}"))
            .isInstanceOfSatisfying(CloudClient.Failure.class,e->{ assertThat(e.status).isEqualTo(429); assertThat(e.retryAfterMs).isEqualTo(7000); assertThat(e.retryable()).isTrue(); });
        assertThat(received.get()).isEqualTo("request-1|0.2|{}");
    }
    @Test void disallowsInsecureRemoteAndEmbeddedCredentials() {
        for(String uri:java.util.List.of("http://example.com/api","https://user:pass@example.com/api","https://example.com/api?token=bad","http://localhost/api"))
            assertThatThrownBy(()->client(uri,false).baseUrl()).isInstanceOf(CloudClient.Failure.class);
        assertThatThrownBy(()->client("http://example.com",true).baseUrl()).isInstanceOf(CloudClient.Failure.class);
    }
    @Test void doesNotFollowRedirects() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/redirect",e->{ e.getResponseHeaders().add("Location","https://example.com"); e.sendResponseHeaders(302,-1); e.close(); }); server.start();
        assertThatThrownBy(()->client("http://127.0.0.1:"+server.getAddress().getPort(),true).request("POST","/redirect","sp","secret","id","{}"))
            .isInstanceOfSatisfying(CloudClient.Failure.class,e->assertThat(e.status).isEqualTo(302));
    }
    @Test void filtersSensitiveStructuredResults() throws Exception {
        var node=new ObjectMapper().readTree("{\"scannedFiles\":120,\"percent\":90,\"path\":\"C:/secret\",\"history\":[{\"url\":\"private\"}],\"token\":\"secret\"}");
        assertThat(CloudPrivacy.result(node).toString()).isEqualTo("{\"scannedFiles\":120,\"percent\":90}");
    }
    @Test void boundsStreamingBodyAndTimesOutAfterHeaders() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var release=new java.util.concurrent.CountDownLatch(1);
        server.createContext("/large",e->{ try { byte[] data=new byte[1048577]; e.sendResponseHeaders(200,data.length); e.getResponseBody().write(data); } finally { e.close(); } });
        server.createContext("/stalled",e->{
            try {
                e.sendResponseHeaders(200,100); e.getResponseBody().write('{'); e.getResponseBody().flush();
                try { release.await(15,java.util.concurrent.TimeUnit.SECONDS); } catch(InterruptedException x) { Thread.currentThread().interrupt(); }
            } finally { e.close(); }
        }); server.start();
        var c=client("http://127.0.0.1:"+server.getAddress().getPort(),true);
        assertThatThrownBy(()->c.request("GET","/large","sp","secret","id",null)).isInstanceOfSatisfying(CloudClient.Failure.class,e->assertThat(e.code).isEqualTo("E_CLOUD_RESPONSE_TOO_LARGE"));
        try {
            long start=System.nanoTime();
            assertThatThrownBy(()->c.request("GET","/stalled","sp","secret","id",null)).isInstanceOfSatisfying(CloudClient.Failure.class,e->assertThat(e.code).isEqualTo("E_CLOUD_TIMEOUT"));
            assertThat(java.time.Duration.ofNanos(System.nanoTime()-start)).isLessThan(java.time.Duration.ofSeconds(13));
        } finally { release.countDown(); }
    }
}
