package io.github.classaegis.server.command;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 事件只唤醒调度；待投递事实始终保留在数据库。 */
@Component
public class DispatchSignal {
    public record Ready() {}
    private final ApplicationEventPublisher events;
    public DispatchSignal(ApplicationEventPublisher events) { this.events=events; }
    public void afterCommit() {
        if(TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { events.publishEvent(new Ready()); }
            });
        } else events.publishEvent(new Ready());
    }
}
