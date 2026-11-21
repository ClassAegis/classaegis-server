package io.github.classaegis.server.campus;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.device.DeviceService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1")
public class CampusController {
    private final NotificationService notifications; private final ConfigurationService configurations; private final DiagnosticService diagnostics; private final DeviceService devices;
    public CampusController(NotificationService notifications,ConfigurationService configurations,DiagnosticService diagnostics,DeviceService devices) { this.notifications=notifications; this.configurations=configurations; this.diagnostics=diagnostics; this.devices=devices; }
    @GetMapping("/notifications") public Object notifications(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit) { return notifications.list(offset,limit); }
    @GetMapping("/notifications/{id}") public Object notification(@PathVariable String id) { return notifications.detail(id); }
    @PostMapping("/notifications") public Object create(@RequestBody JsonNode body,Authentication auth) { return notifications.create(body,auth.getName()); }
    @GetMapping("/notification-templates") public Object templates() { return notifications.templates(); }
    @PutMapping("/notification-templates/{id}") public Object template(@PathVariable String id,@RequestBody JsonNode body,Authentication auth) {
        if(!id.matches("[a-zA-Z0-9-]{1,36}")) throw ApiException.invalid("invalid template id"); return notifications.template(id,body,auth.getName());
    }
    @GetMapping("/device-configurations/{id}") public Object configuration(@PathVariable String id) { return configurations.detail(id); }
    @GetMapping("/device-configurations") public Object configurations(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit) { return configurations.list(offset,limit); }
    @PostMapping("/device-configurations/preview") public Object preview(@RequestBody JsonNode body,Authentication auth) { return configurations.preview(body,auth.getName()); }
    @PostMapping("/device-configurations/previews/{id}/apply") public Object apply(@PathVariable String id,Authentication auth) { return configurations.apply(id,auth.getName()); }
    @PostMapping("/diagnostics/devices/{id}/requests") public Object request(@PathVariable String id,Authentication auth) { return diagnostics.request(id,auth.getName()); }
    @GetMapping("/diagnostics/requests") public Object requests(@RequestParam(required=false) String deviceId,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit) { return diagnostics.requests(deviceId,offset,limit); }
    @GetMapping("/diagnostics/reports") public Object reports(@RequestParam(required=false) String deviceId,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit) { return diagnostics.list(deviceId,offset,limit); }
    @GetMapping("/diagnostics/reports/{id}") public Object report(@PathVariable String id) { return diagnostics.detail(id); }
    @PostMapping("/device-channel/{sn}/configuration/sync") public Object sync(@PathVariable String sn,@RequestHeader(value="Authorization",defaultValue="") String auth,@RequestBody JsonNode body) { return configurations.sync(device(sn,auth),body); }
    @PostMapping("/device-channel/{sn}/notification-events") public Object events(@PathVariable String sn,@RequestHeader(value="Authorization",defaultValue="") String auth,@RequestBody JsonNode body) { return notifications.events(device(sn,auth),body); }
    @PostMapping("/device-channel/{sn}/diagnostic-reports") public Object upload(@PathVariable String sn,@RequestHeader(value="Authorization",defaultValue="") String auth,@RequestBody JsonNode body) { return diagnostics.submit(device(sn,auth),body); }
    private String device(String sn,String auth) {
        if(!auth.startsWith("Bearer ")) throw ApiException.auth(); return Db.str(devices.authenticate(sn,auth.substring(7)),"device_id");
    }
}
