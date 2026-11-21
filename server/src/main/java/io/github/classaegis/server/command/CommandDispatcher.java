package io.github.classaegis.server.command;

import io.github.classaegis.server.common.Db;
import io.github.classaegis.server.mqtt.MqttGateway;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** 单实例、有界并发；同设备只存在一个未完成 PUBACK，重启由数据库恢复。 */
@Component
public class CommandDispatcher {
    private static final Logger LOG=LoggerFactory.getLogger(CommandDispatcher.class);
    private final Db db; private final MqttGateway mqtt; private final boolean enabled;
    private final int concurrency;
    private final Set<String> busy=ConcurrentHashMap.newKeySet();
    private final AtomicBoolean queued=new AtomicBoolean();
    private final ExecutorService worker=Executors.newSingleThreadExecutor(Thread.ofPlatform().name("command-dispatch").factory());
    private final ExecutorService completions=Executors.newVirtualThreadPerTaskExecutor();
    private volatile boolean stopped;
    public CommandDispatcher(Db db,MqttGateway mqtt,@Value("${sp.dispatch.enabled:true}") boolean enabled,
                             @Value("${sp.dispatch.max-inflight:64}") int concurrency) {
        if(concurrency<1 || concurrency>1024) throw new IllegalArgumentException("dispatch max-inflight must be 1..1024");
        this.db=db; this.mqtt=mqtt; this.enabled=enabled; this.concurrency=concurrency;
    }
    @EventListener public void ready(DispatchSignal.Ready event) { wake(); }
    @Scheduled(initialDelay=5000,fixedDelay=1000) public void recover() { wake(); }
    public void wake() {
        if(!enabled || stopped || !queued.compareAndSet(false,true)) return;
        try { worker.execute(()->{
            queued.set(false);
            try { pump(); } catch(Exception e) { LOG.warn("Command dispatch scan failed ({})",e.getClass().getSimpleName()); }
        }); } catch(RejectedExecutionException e) { queued.set(false); }
    }
    private void pump() {
        if(stopped || !mqtt.connected() || busy.size()>=concurrency) return;
        // 每设备只取最早到期项；未完成首次 Broker 确认的前序命令阻止后序首次投递。
        var rows=db.list("SELECT c.id,c.wire,c.device_id,d.sn FROM command_target c JOIN command_delivery q ON q.target_id=c.id JOIN command_task t ON t.id=c.task_id JOIN device d ON d.id=c.device_id WHERE c.dispatch_allowed=TRUE AND c.status IN ('PENDING','DELIVERED') AND q.next_attempt_at<=? AND t.expires_at>? AND d.online=TRUE AND NOT EXISTS (SELECT 1 FROM command_target older JOIN command_task ot ON ot.id=older.task_id WHERE older.device_id=c.device_id AND older.seq<c.seq AND older.dispatch_allowed=TRUE AND older.status IN ('PENDING','DELIVERED') AND older.delivered_at IS NULL AND ot.expires_at>?) ORDER BY c.created_at,c.seq LIMIT 2048",Db.now(),Db.now(),Db.now());
        for(var row:rows) {
            if(busy.size()>=concurrency) break;
            String device=Db.str(row,"device_id"),id=Db.str(row,"id");
            if(!busy.add(device)) continue;
            try {
                // 查询快照可能在前一次 PUBACK 后过时；发送前原子占位，避免旧行再次投递。
                // 崩溃留下的占位只延后同一 msgId 的重试，不丢失队列事实。
                int reserved=db.update("UPDATE command_delivery SET next_attempt_at=? WHERE target_id=? AND next_attempt_at<=?",Db.now()+30000,id,Db.now());
                if(reserved==0) { busy.remove(device); continue; }
                // 占位仅锁投递记录，避免多表 UPDATE 与批量创建持有的设备锁相互等待。
                if(db.count("SELECT COUNT(*) FROM command_target c JOIN command_task t ON t.id=c.task_id JOIN device d ON d.id=c.device_id WHERE c.id=? AND c.dispatch_allowed=TRUE AND c.status IN ('PENDING','DELIVERED') AND t.expires_at>? AND d.online=TRUE",id,Db.now())==0) { busy.remove(device); continue; }
                mqtt.publishAsync(Db.str(row,"sn"),Db.str(row,"wire")).orTimeout(5,TimeUnit.SECONDS)
                    .whenCompleteAsync((ignored,error)->{
                        try {
                            if(error==null) {
                                db.update("UPDATE command_target SET status='DELIVERED',delivered_at=COALESCE(delivered_at,?) WHERE id=? AND status IN ('PENDING','DELIVERED')",Db.now(),id);
                                db.update("UPDATE command_delivery SET attempts=attempts+1,next_attempt_at=?,last_error=NULL WHERE target_id=?",Db.now()+30000,id);
                            } else db.update("UPDATE command_delivery SET attempts=attempts+1,next_attempt_at=?,last_error=? WHERE target_id=?",Db.now()+30000,error.getClass().getSimpleName(),id);
                        } catch(Exception e) { LOG.warn("Delivery outcome persistence failed ({})",e.getClass().getSimpleName()); }
                        finally { busy.remove(device); wake(); }
                    },completions);
            } catch(Exception e) { busy.remove(device); LOG.warn("Async publish unavailable ({})",e.getClass().getSimpleName()); break; }
        }
    }
    public int inFlight() { return busy.size(); }
    @PreDestroy public void close() {
        stopped=true; worker.shutdown(); completions.shutdown();
        try { if(!completions.awaitTermination(10,TimeUnit.SECONDS)) completions.shutdownNow(); }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
