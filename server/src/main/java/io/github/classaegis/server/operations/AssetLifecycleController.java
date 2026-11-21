package io.github.classaegis.server.operations;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/ops/asset-lifecycle")
public class AssetLifecycleController {
    private final AssetLifecycleService assets;

    public AssetLifecycleController(AssetLifecycleService assets) {
        this.assets = assets;
    }

    @GetMapping
    public Object list(@RequestParam(defaultValue = "") String q,@RequestParam(defaultValue = "0") int offset,
                       @RequestParam(defaultValue = "20") int limit) {
        return assets.list(q,offset,limit);
    }

    @GetMapping("/{id}")
    public Object detail(@PathVariable String id,@RequestParam(defaultValue = "0") int eventOffset,
                         @RequestParam(defaultValue = "0") int orderOffset,@RequestParam(defaultValue = "20") int limit) {
        return assets.detail(id,eventOffset,orderOffset,limit);
    }

    @PutMapping("/{id}")
    public Object save(@PathVariable String id,@RequestBody JsonNode body,Authentication auth) {
        return assets.save(id,body,auth.getName());
    }

    @PostMapping("/{id}/events")
    public Object record(@PathVariable String id,@RequestBody JsonNode body,Authentication auth) {
        return assets.record(id,body,auth.getName());
    }
}
