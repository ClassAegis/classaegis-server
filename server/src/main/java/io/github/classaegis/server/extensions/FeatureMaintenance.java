package io.github.classaegis.server.extensions;

import io.github.classaegis.server.common.Db;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Component
@ConditionalOnProperty(name="sp.operations.jobs-enabled",havingValue="true",matchIfMissing=true)
public class FeatureMaintenance {
    private final Db db;
    public FeatureMaintenance(Db db) {this.db=db;}
    @Scheduled(initialDelay=60000,fixedDelay=60000) public void purgeSecrets() {
        // 保留请求幂等身份和任务历史，只擦除已失效或全部终结任务的产品密钥密文。
        db.update("UPDATE feature_request r SET r.secret_cipher=NULL WHERE r.secret_cipher IS NOT NULL AND (r.expires_at<=? OR (r.task_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM command_target t WHERE t.task_id=r.task_id AND t.status IN ('PENDING','DELIVERED','EXECUTING'))))",Db.now());
    }
}
