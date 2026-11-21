package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.common.Db;
import io.github.classaegis.server.device.DeviceService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import java.io.IOException;

@RestController
public class ResourceCacheController {
    private final ResourceCache cache;
    private final DeviceService devices;
    public ResourceCacheController(ResourceCache cache,DeviceService devices) {
        this.cache=cache;
        this.devices=devices;
    }

    @GetMapping("/api/v1/ops/resource-cache")
    public Object list(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {
        return cache.list(offset,limit);
    }
    @PutMapping("/api/v1/ops/resource-cache/settings")
    public Object settings(@RequestBody JsonNode body,Authentication auth) {
        return cache.save(body,auth.getName());
    }
    @PostMapping(path="/api/v1/ops/resource-cache/files",consumes="application/octet-stream")
    public Object upload(@RequestParam String name,HttpServletRequest request,Authentication auth) throws IOException {
        return cache.upload(name,request.getInputStream(),auth.getName());
    }
    @GetMapping("/api/v1/ops/resource-cache/files/{hash}")
    public void download(@PathVariable String hash,@RequestHeader(value="Range",required=false) String range,
                         @RequestHeader(value="If-Range",required=false) String ifRange,HttpServletResponse response) throws IOException {
        cache.download(hash,range,ifRange,response);
    }
    @DeleteMapping("/api/v1/ops/resource-cache/files/{hash}")
    public void delete(@PathVariable String hash,Authentication auth) {
        cache.delete(hash,auth.getName());
    }
    @PostMapping("/api/v1/ops/resource-cache/files/{hash}/distribute")
    public Object distribute(@PathVariable String hash,@RequestBody JsonNode body,Authentication auth) {
        return cache.distribute(hash,body,auth.getName());
    }
    @GetMapping("/api/v1/device-channel/{sn}/resource-cache/{hash}")
    public void downloadForDevice(@PathVariable String sn,@PathVariable String hash,@RequestParam String messageId,
            @RequestHeader(value="Authorization",defaultValue="") String auth,
            @RequestHeader(value="Range",required=false) String range,
            @RequestHeader(value="If-Range",required=false) String ifRange,HttpServletResponse response) throws IOException {
        if(!auth.startsWith("Bearer ")) throw ApiException.auth();
        String device=Db.str(devices.authenticate(sn,auth.substring(7)),"device_id");
        cache.downloadForDevice(device,hash,messageId,range,ifRange,response);
    }
}
