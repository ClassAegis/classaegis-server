package io.github.classaegis.server.extensions;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.device.DeviceService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/device-channel/{sn}/extensions")
public class FeatureDeviceController {
    private final DeviceService devices;private final FeatureReportService reports;private final FeaturePolicyService policies;private final FeatureExitService exits;private final FeatureAssetService assets;
    public FeatureDeviceController(DeviceService devices,FeatureReportService reports,FeaturePolicyService policies,FeatureExitService exits,FeatureAssetService assets) {this.devices=devices;this.reports=reports;this.policies=policies;this.exits=exits;this.assets=assets;}
    private String device(String sn,String auth) {if(!auth.startsWith("Bearer "))throw ApiException.auth();return Db.str(devices.authenticate(sn,auth.substring(7)),"device_id");}
    @PostMapping("/reports") public Object report(@PathVariable String sn,@RequestHeader(value="Authorization",defaultValue="") String auth,@RequestBody JsonNode b) {return reports.submit(device(sn,auth),b);}
    @PostMapping("/assets") public Object asset(@PathVariable String sn,@RequestHeader(value="Authorization",defaultValue="") String auth,@RequestBody JsonNode b) {String id=device(sn,auth);return assets.save(b,id,id);}
    @PostMapping("/assets/{id}/download") public Object asset(@PathVariable String sn,@PathVariable String id,@RequestHeader(value="Authorization",defaultValue="") String auth,HttpServletResponse response) {response.setHeader("Cache-Control","no-store");return assets.deviceContent(id,device(sn,auth));}
    @PostMapping("/command-receipts") public Object receipt(@PathVariable String sn,@RequestHeader(value="Authorization",defaultValue="") String auth,@RequestBody JsonNode b) {return reports.receipt(device(sn,auth),b);}
    @PostMapping("/activation/{id}") public Object activation(@PathVariable String sn,@PathVariable String id,@RequestHeader(value="Authorization",defaultValue="") String auth,HttpServletResponse response) {response.setHeader("Cache-Control","no-store");return policies.activation(device(sn,auth),id);}
    @PostMapping("/exit-requests") public Object exit(@PathVariable String sn,@RequestHeader(value="Authorization",defaultValue="") String auth,@RequestBody JsonNode b) {return exits.request(device(sn,auth),b);}
    @PostMapping("/exit-requests/{id}/consume") public Object consume(@PathVariable String sn,@PathVariable String id,@RequestHeader(value="Authorization",defaultValue="") String auth,@RequestBody JsonNode b) {return exits.consume(device(sn,auth),id,b);}
}
