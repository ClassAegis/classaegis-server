package io.github.classaegis.server.common;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
@Configuration
public class Schedulers {
    @Bean public ThreadPoolTaskScheduler backupScheduler() { var pool=new ThreadPoolTaskScheduler(); pool.setPoolSize(1); pool.setThreadNamePrefix("local-backup-"); pool.setWaitForTasksToCompleteOnShutdown(true); pool.setAwaitTerminationSeconds(30); return pool; }
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name="sp.scheduling-enabled",havingValue="true",matchIfMissing=true)
    static class EnableJobs {}
    @Bean public ThreadPoolTaskScheduler taskScheduler() { var pool=new ThreadPoolTaskScheduler(); pool.setPoolSize(3); pool.setThreadNamePrefix("campus-"); pool.setWaitForTasksToCompleteOnShutdown(true); pool.setAwaitTerminationSeconds(10); return pool; }
    @Bean public ThreadPoolTaskScheduler cloudScheduler() { var pool=new ThreadPoolTaskScheduler(); pool.setPoolSize(1); pool.setThreadNamePrefix("cloud-"); pool.setWaitForTasksToCompleteOnShutdown(true); pool.setAwaitTerminationSeconds(15); return pool; }
    @Bean public ThreadPoolTaskScheduler cacheScheduler() { var pool=new ThreadPoolTaskScheduler(); pool.setPoolSize(1); pool.setThreadNamePrefix("metric-cache-"); return pool; }
    @Bean public ThreadPoolTaskScheduler cloudAckScheduler() { var pool=new ThreadPoolTaskScheduler(); pool.setPoolSize(1); pool.setThreadNamePrefix("cloud-ack-"); return pool; }
    @Bean public ThreadPoolTaskScheduler cloudUploadScheduler() { var pool=new ThreadPoolTaskScheduler(); pool.setPoolSize(1); pool.setThreadNamePrefix("cloud-upload-"); return pool; }
    @Bean public ThreadPoolTaskScheduler cloudPollScheduler() { var pool=new ThreadPoolTaskScheduler(); pool.setPoolSize(1); pool.setThreadNamePrefix("cloud-poll-"); return pool; }
    @Bean public ThreadPoolTaskScheduler cloudNotifyScheduler() { var pool=new ThreadPoolTaskScheduler(); pool.setPoolSize(1); pool.setThreadNamePrefix("cloud-notify-"); return pool; }
}
