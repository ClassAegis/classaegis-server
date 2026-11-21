package io.github.classaegis.server.device;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import static org.mockito.Mockito.*;

class MetricCacheTest {
    @Test void disabledCacheDoesNotResolveRedisOrAttemptWrites() {
        @SuppressWarnings("unchecked") var provider=(ObjectProvider<StringRedisTemplate>)mock(ObjectProvider.class);
        var cache=new MetricCache(provider,false);
        for(int i=0;i<10001;i++) cache.offer("device-"+i,"{}");
        cache.flush();
        verifyNoInteractions(provider);
    }
}
