package io.github.classaegis.server.device;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/device-groups")
public class DeviceGroupController {
    private final DeviceGroupService groups;
    public DeviceGroupController(DeviceGroupService groups) { this.groups=groups; }
    public record Create(@NotBlank @Size(max=128) String name,@Size(max=36) String parentId,@Min(-100000) @Max(100000) int sort) {}
    public record Update(@Size(max=128) String name,@Size(max=36) String parentId,@Min(-100000) @Max(100000) Integer sort) {}
    public record Assign(@Size(max=36) String groupId) {}
    @GetMapping public Object list() { return groups.list(); }
    @PostMapping public Object create(@Valid @RequestBody Create body, Authentication auth) { return groups.create(body.name(),body.parentId(),body.sort(),auth.getName()); }
    @PatchMapping("/{id}") public Object update(@PathVariable String id,@Valid @RequestBody Update body,Authentication auth) { return groups.rename(id,body.name(),body.parentId(),body.sort(),auth.getName()); }
    @DeleteMapping("/{id}") public Object delete(@PathVariable String id,Authentication auth) { groups.delete(id,auth.getName()); return Map.of("deleted",true,"id",id); }
    @PutMapping("/devices/{deviceId}") public Object assign(@PathVariable String deviceId,@Valid @RequestBody Assign body,Authentication auth) { return groups.assign(deviceId,body.groupId(),auth.getName()); }
}
