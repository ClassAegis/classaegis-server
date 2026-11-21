package io.github.classaegis.server.push;

import io.github.classaegis.server.common.Json;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class EventPush extends TextWebSocketHandler {
    private final ConcurrentHashMap<String,WebSocketSession> sessions=new ConcurrentHashMap<>(); private final Json json;
    public EventPush(Json json) { this.json=json; }
    @Override public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(4096); sessions.put(session.getId(),new org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator(session,1000,65536));
    }
    @Override public void afterConnectionClosed(WebSocketSession session,CloseStatus status) { sessions.remove(session.getId()); }
    public void afterCommit(String type,Object value) {
        String message=json.write(Map.of("type",type,"data",value));
        if(TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { send(message); }
        }); else send(message);
    }
    private void send(String message) {
        for(var entry:sessions.entrySet()) try {
            var session=entry.getValue();
            if(session.isOpen()) session.sendMessage(new TextMessage(message)); else sessions.remove(entry.getKey());
        } catch(Exception e) { sessions.remove(entry.getKey()); try { entry.getValue().close(); } catch(Exception ignored) {} }
    }
}
