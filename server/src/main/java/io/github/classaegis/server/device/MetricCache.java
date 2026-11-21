package io.github.classaegis.server.device;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/** 缓存失败不阻塞 MQTT 消费；只保留最新快照，限制内存积压。 */
@Component
public class MetricCache {
    private final ConcurrentHashMap<String,String> pending=new ConcurrentHashMap<>();
    private final ObjectProvider<StringRedisTemplate> redis;
    private final boolean enabled;
    public MetricCache(ObjectProvider<StringRedisTemplate> redis,@Value("${sp.cache.enabled:true}") boolean enabled) {
        this.redis=redis; this.enabled=enabled;
    }
    public void offer(String id,String metrics) { if(enabled && (pending.size()<10000 || pending.containsKey(id))) pending.put(id,metrics); }
    @Scheduled(fixedDelay=1000,scheduler="cacheScheduler") public void flush() {
        if(!enabled || pending.isEmpty()) return;
        var template=redis.getIfAvailable();
        if(template==null) return;
        int sent=0;
        for(var entry:pending.entrySet()) {
            if(sent++>=100) break;
            try { template.opsForValue().set("device:metrics:"+entry.getKey(),entry.getValue(),Duration.ofSeconds(300)); pending.remove(entry.getKey(),entry.getValue()); }
            catch(Exception e) { break; }
        }
    }
}
