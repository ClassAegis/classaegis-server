package io.github.classaegis.server.device;

import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.common.Db;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class DeviceController {
    private final DeviceService devices; private final CommandService commands;
    public DeviceController(DeviceService devices,CommandService commands) { this.devices=devices; this.commands=commands; }
    public record Activation(@NotBlank @Size(max=64) String schoolCode,@NotBlank @Size(max=128) String sn,@NotBlank @Size(max=256) String activationCode,@NotBlank @Size(max=16) String protocolVersion,@NotBlank @Size(max=32) String agentVersion) {}
    public record CodeRequest(@Min(1) @Max(1440) int validMinutes) {}
    @PostMapping("/admin/activation-codes") public Object code(Authentication auth,@Valid @RequestBody CodeRequest body) { return devices.activationCode(auth.getName(),body.validMinutes()); }
    @PostMapping("/devices/activate") public Object activate(@Valid @RequestBody Activation b) { return devices.activate(b.schoolCode(),b.sn(),b.activationCode(),b.protocolVersion(),b.agentVersion()); }
    @GetMapping("/devices") public Object list(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="100") int limit,
                                                @RequestParam(required=false) String q,@RequestParam(required=false) Boolean online,
                                                @RequestParam(required=false) String groupId) { return devices.list(offset,limit,q,online,groupId); }
    @GetMapping("/devices/{id}") public Object detail(@PathVariable String id) { return devices.detail(id); }
    @GetMapping("/devices/{sn}/pending-commands") public Object pending(@PathVariable String sn,@RequestHeader(value="Authorization",defaultValue="") String auth,@RequestParam(defaultValue="0") long afterSeq,@RequestParam(defaultValue="100") int limit,HttpServletResponse response) {
        var device=devices.authenticate(sn,bearer(auth));
        var out=commands.pending(Db.str(device,"device_id"),afterSeq,limit);
        response.setHeader("X-Ocm-Server-Time",Long.toString(Db.now())); response.setHeader("X-Ocm-Pending-Count",out.get("pendingCount").toString());
        return out;
    }
    @PostMapping("/devices/{sn}/credentials/rotate") public Object rotate(@PathVariable String sn,@RequestHeader(value="Authorization",defaultValue="") String auth) { return devices.rotate(sn,bearer(auth)); }
    @GetMapping("/agent/version") public Object version(@RequestParam String protocolVersion,@RequestParam String agentVersion) {
        if(!"0.1".equals(protocolVersion)) throw new ApiException(409,"E_VERSION_UNSUPPORTED","unsupported device protocol");
        return Map.of("protocolVersion","0.1","minAgentVersion","0.1.0","latestVersion","0.1.0","required",false,"capabilities",java.util.List.of("device_state","command_relay"));
    }
    private String bearer(String auth) { if(!auth.startsWith("Bearer ")) throw ApiException.auth(); return auth.substring(7); }
}
