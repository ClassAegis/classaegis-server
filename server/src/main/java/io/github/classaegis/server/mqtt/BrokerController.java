package io.github.classaegis.server.mqtt;

import tools.jackson.databind.JsonNode;
import io.github.classaegis.server.auth.SchoolContext;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.device.DeviceService;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

/** 仅 Broker 内部网络调用；独立共享密钥，不能作为管理或设备 HTTP 凭据。 */
@RestController
@RequestMapping("/internal/mqtt")
public class BrokerController {
    private final Secrets secrets; private final DeviceService devices; private final SchoolContext school;
    public BrokerController(Secrets secrets,DeviceService devices,SchoolContext school) { this.secrets=secrets; this.devices=devices; this.school=school; }
    @PostMapping("/authenticate") public Map<String,Object> authenticate(@RequestHeader(value="X-Sp-Broker-Key",defaultValue="") String key,@RequestBody JsonNode b) {
        if(!Secrets.equal(key,secrets.brokerKey())) return denied();
        String user=b.path("username").asText(), password=b.path("password").asText();
        if(user.equals("server")) return Secrets.equal(password,secrets.brokerKey()) ? Map.of("result","allow","is_superuser",false) : denied();
        try { DeviceService.validateSN(user); devices.authenticate(user,password); return Map.of("result","allow","is_superuser",false); }
        catch(Exception e) { return denied(); }
    }
    @PostMapping("/authorize") public Map<String,Object> authorize(@RequestHeader(value="X-Sp-Broker-Key",defaultValue="") String key,@RequestBody JsonNode b) {
        if(!Secrets.equal(key,secrets.brokerKey())) return denied();
        String user=b.path("username").asText(), topic=b.path("topic").asText(), action=b.path("action").asText();
        if(user.equals("server")) return topic.startsWith("classaegis/"+school.code()+"/") && (action.equals("publish") || action.equals("subscribe")) ? Map.of("result","allow") : denied();
        try { DeviceService.validateSN(user); } catch(Exception e) { return denied(); }
        String base="classaegis/"+school.code()+"/"+user+"/";
        boolean allow=action.equals("subscribe") && topic.equals(base+"cmd/down") || action.equals("publish") && java.util.Set.of(base+"cmd/up",base+"hb",base+"lwt").contains(topic);
        return allow?Map.of("result","allow"):denied();
    }
    private Map<String,Object> denied() { return Map.of("result","deny"); }
}
