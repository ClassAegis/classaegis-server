package io.github.classaegis.server.cloud;

import io.github.classaegis.server.SpProperties;
import io.github.classaegis.server.common.Json;
import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.*;

@Component
public class CloudClient {
    private final SpProperties props; private final Json json;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    public CloudClient(SpProperties props,Json json) { this.props=props; this.json=json; }
    public static class Failure extends RuntimeException {
        public final int status; public final String code; public final long retryAfterMs;
        public Failure(int status,String code,long retryAfterMs) { super(code); this.status=status; this.code=code; this.retryAfterMs=retryAfterMs; }
        public boolean retryable() { return status==0 || status==408 || status==429 || status>=500; }
    }
    public String baseUrl() {
        URI uri;
        try { uri=URI.create(props.cloud().baseUrl()); } catch(Exception e) { throw new Failure(400,"E_CLOUD_CONFIG",0); }
        boolean testHttp=props.cloud().allowHttpForTests() && "http".equals(uri.getScheme()) && java.util.Set.of("localhost","127.0.0.1","[::1]").contains(uri.getHost());
        if(uri.getHost()==null || uri.getUserInfo()!=null || uri.getQuery()!=null || uri.getFragment()!=null || !("https".equals(uri.getScheme()) || testHttp)) throw new Failure(400,"E_CLOUD_CONFIG",0);
        return uri.toString().replaceAll("/+$","");
    }
    public JsonNode request(String method,String path,String spId,String token,String requestId,String body) {
        var builder=HttpRequest.newBuilder(URI.create(baseUrl()+path)).timeout(Duration.ofSeconds(10))
            .header("X-Ocm-Protocol","0.2").header("X-Ocm-Request-Id",requestId).header("Accept","application/json");
        if(spId!=null && !spId.isBlank()) builder.header("X-Ocm-Sp-Id",spId);
        if(token!=null && !token.isBlank()) builder.header("Authorization","Bearer "+token);
        if(body==null) builder.method(method,HttpRequest.BodyPublishers.noBody());
        else builder.header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(body));
        CompletableFuture<HttpResponse<byte[]>> exchange=null;
        try {
            exchange=http.sendAsync(builder.build(),ignored->new BoundedBody());
            var response=exchange.get(10,TimeUnit.SECONDS);
            byte[] bytes=response.body();
            if(response.statusCode()<200 || response.statusCode()>=300) {
                String code="E_CLOUD_HTTP_"+response.statusCode();
                try { String candidate=json.read(new String(bytes,java.nio.charset.StandardCharsets.UTF_8)).path("code").asText(); if(candidate.matches("E_[A-Z0-9_]{1,60}")) code=candidate; } catch(Exception ignored) {}
                throw new Failure(response.statusCode(),code,retryAfter(response.headers().firstValue("Retry-After").orElse("")));
            }
            return bytes.length==0?json.mapper.createObjectNode():json.read(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
        } catch(Failure e) { throw e; }
        catch(InterruptedException e) { if(exchange!=null) exchange.cancel(true); Thread.currentThread().interrupt(); throw new Failure(0,"E_CLOUD_INTERRUPTED",0); }
        catch(TimeoutException e) { if(exchange!=null) exchange.cancel(true); throw new Failure(0,"E_CLOUD_TIMEOUT",0); }
        catch(ExecutionException e) {
            Throwable cause=e.getCause(); while(cause instanceof CompletionException && cause.getCause()!=null) cause=cause.getCause();
            if(cause instanceof Failure failure) throw failure;
            throw new Failure(0,"E_CLOUD_NETWORK",0);
        }
        catch(IllegalArgumentException e) { throw new Failure(502,"E_CLOUD_RESPONSE_INVALID",0); }
    }
    /** 限制完整响应体，并由 request 的总截止时间取消停滞的响应流。 */
    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body=new CompletableFuture<>();
        private final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        @Override public CompletionStage<byte[]> getBody() { return body; }
        @Override public void onSubscribe(Flow.Subscription value) { subscription=value; value.request(1); }
        @Override public void onNext(List<ByteBuffer> buffers) {
            for(var buffer:buffers) {
                if(buffer.remaining()>1048576-bytes.size()) { subscription.cancel(); body.completeExceptionally(new Failure(502,"E_CLOUD_RESPONSE_TOO_LARGE",0)); return; }
                byte[] chunk=new byte[buffer.remaining()]; buffer.get(chunk); bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable error) { body.completeExceptionally(error); }
        @Override public void onComplete() { body.complete(bytes.toByteArray()); }
    }
    static long retryAfter(String value) {
        try { return Math.max(0,Math.min(86400000,Math.multiplyExact(Long.parseLong(value),1000))); }
        catch(Exception ignored) { try { return Math.max(0,Math.min(86400000,ZonedDateTime.parse(value,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()-System.currentTimeMillis())); } catch(Exception e) { return 0; } }
    }
    public static long backoff(int attempts,long retryAfter) {
        long ceiling=Math.min(300000,1000L << Math.min(18,Math.max(0,attempts)));
        return Math.max(retryAfter,java.util.concurrent.ThreadLocalRandom.current().nextLong(Math.max(1,ceiling/2),ceiling+1));
    }
}
