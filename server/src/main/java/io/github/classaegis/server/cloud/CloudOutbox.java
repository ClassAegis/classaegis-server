package io.github.classaegis.server.cloud;

import io.github.classaegis.server.SpProperties;
import io.github.classaegis.server.common.Db;
import io.github.classaegis.server.common.Json;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

@Service
public class CloudOutbox {
    private final Db db; private final Json json; private final SpProperties props;
    public CloudOutbox(Db db, Json json, SpProperties props) { this.db = db; this.json = json; this.props = props; }
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(String kind, List<?> items) {
        if (!props.cloud().enabled() || items.isEmpty()) return;
        if (items.size() > 100) throw new IllegalArgumentException("batch limit 100");
        String batchId = Db.id();
        db.update("INSERT INTO cloud_outbox(request_id,batch_id,kind,body,created_at) VALUES(?,?,?,?,?)", Db.id(), batchId, kind, json.write(Map.of("batchId", batchId, "items", items)), Db.now());
    }
}
