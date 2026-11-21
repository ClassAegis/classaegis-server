package io.github.classaegis.server.command;

import tools.jackson.databind.JsonNode;
import io.github.classaegis.server.audit.AuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class CommandController {
    private final CommandService commands; private final AuditService audit;
    public CommandController(CommandService commands,AuditService audit) { this.commands=commands; this.audit=audit; }
    public record Create(@NotEmpty @Size(max=100) List<@NotBlank String> deviceIds,@NotBlank String type,@NotNull JsonNode payload,@Positive long expiresAt) {}
    @PostMapping("/commands") public Object create(Authentication auth,@Valid @RequestBody Create b) {
        if("DIAGNOSTICS_COLLECT".equals(b.type())) throw new io.github.classaegis.server.common.ApiException(400,"E_USE_DIAGNOSTIC_API","use the diagnostic request endpoint");
        return commands.create(b.deviceIds(),b.type(),b.payload(),b.expiresAt(),auth.getName(),null,null,true);
    }
    @GetMapping("/commands") public Object list(@RequestParam(defaultValue="100") int limit) { return commands.list(limit); }
    @GetMapping("/commands/{id}") public Object detail(@PathVariable String id) { return commands.detail(id); }
    @PostMapping("/commands/{id}/retry") public Object retry(@PathVariable String id,Authentication auth) { return commands.retry(id,auth.getName()); }
    @GetMapping("/audit-logs") public Object audit(@RequestParam(defaultValue="9223372036854775807") long before,@RequestParam(defaultValue="100") int limit) { return audit.list(before,limit); }
}
