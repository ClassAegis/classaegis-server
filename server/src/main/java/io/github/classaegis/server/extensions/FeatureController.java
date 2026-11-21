package io.github.classaegis.server.extensions;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import io.github.classaegis.server.common.*;

@RestController
@RequestMapping("/api/v1/ops/extensions")
public class FeatureController {
    private final FeaturePolicyService policies;private final FeatureReportService reports;private final FeatureAccessService access;private final FeatureExitService exits;private final FeatureAssetService assets;private final FeatureSupport f;
    public FeatureController(FeaturePolicyService policies,FeatureReportService reports,FeatureAccessService access,FeatureExitService exits,FeatureAssetService assets,FeatureSupport f) {this.policies=policies;this.reports=reports;this.access=access;this.exits=exits;this.assets=assets;this.f=f;}
    @ModelAttribute public void active(Authentication a,HttpServletRequest request) {
        String role=Db.str(f.user(a.getName()),"role"),path=request.getRequestURI();
        if((path.contains("/extensions/teachers") || path.contains("/extensions/grants")) && !role.equals("ADMIN"))throw ApiException.denied();
        boolean self=path.endsWith("/extensions/me") || path.contains("/extensions/me/"),decision=path.matches(".*/extensions/exit-requests/[^/]+/decision");
        if(!request.getMethod().equals("GET") && !self && !decision && role.equals("AUDITOR"))throw ApiException.denied();
    }
    @GetMapping("/catalog") public Object catalog() {return policies.catalog();}
    @GetMapping("/assets") public Object assets(@RequestParam String kind,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {return assets.list(kind,offset,limit);}
    @PostMapping("/assets") public Object asset(@RequestBody JsonNode b,Authentication a) {return assets.save(b,null,a.getName());}
    @DeleteMapping("/assets/{id}") public Object deleteAsset(@PathVariable String id,Authentication a) {return assets.delete(id,a.getName());}
    @GetMapping("/assets/{id}/content") public org.springframework.http.ResponseEntity<byte[]> asset(@PathVariable String id) {
        var asset=assets.content(id);return org.springframework.http.ResponseEntity.ok().header("Cache-Control","no-store").header("X-Content-Type-Options","nosniff").contentType(org.springframework.http.MediaType.parseMediaType(Db.str(asset,"mime"))).body(java.util.Base64.getDecoder().decode(Db.str(asset,"content_base64")));
    }
    @GetMapping("/assets/{id}/preview") public org.springframework.http.ResponseEntity<?> previewAsset(@PathVariable String id) {
        var asset=assets.content(id);return org.springframework.http.ResponseEntity.ok().header("Cache-Control","no-store").body(java.util.Map.of("mime",asset.get("mime"),"base64",asset.get("content_base64")));
    }
    @GetMapping("/recipients") public Object recipients() {return f.db.list("SELECT id,display_name,username FROM sys_user WHERE school_id=? AND enabled=TRUE ORDER BY username",f.school.id());}
    @GetMapping("/policies") public Object policies(@RequestParam(defaultValue="") String feature,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {return policies.policies(feature,offset,limit);}
    @PostMapping("/policies") public Object policy(@RequestBody JsonNode b,Authentication a) {return policies.save(null,b,a.getName());}
    @PutMapping("/policies/{id}") public Object policy(@PathVariable String id,@RequestBody JsonNode b,Authentication a) {return policies.save(id,b,a.getName());}
    @GetMapping("/policies/{id}/history") public Object history(@PathVariable String id,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {return policies.history(id,offset,limit);}
    @GetMapping("/policies/{id}/conflicts") public Object conflicts(@PathVariable String id) {return policies.conflicts(id);}
    @PostMapping("/policies/{id}/restore") public Object restore(@PathVariable String id,@RequestBody JsonNode b,Authentication a) {return policies.restore(id,b,a.getName());}
    @PostMapping("/policies/{id}/apply") public Object apply(@PathVariable String id,@RequestBody JsonNode b,Authentication a) {return policies.apply(id,b,a.getName());}
    @PostMapping("/actions") public Object action(@RequestBody JsonNode b,Authentication a) {return policies.action(b,a.getName());}
    @GetMapping("/jobs") public Object jobs(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {return policies.jobs(offset,limit);}
    @GetMapping("/inventory") public Object inventory(@RequestParam(defaultValue="") String deviceId,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {return reports.inventory(deviceId,offset,limit);}
    @GetMapping("/reports") public Object reports(@RequestParam String kind,@RequestParam(defaultValue="") String deviceId,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {return reports.reports(kind,deviceId,offset,limit);}
    @GetMapping("/analytics") public Object analytics(@RequestParam(defaultValue="teacher") String dimension,@RequestParam long from,@RequestParam long to,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {return reports.analytics(dimension,from,to,offset,limit);}
    @PostMapping("/risks/{id}/review") public Object review(@PathVariable String id,@RequestBody JsonNode b,Authentication a) {return reports.review(id,b,a.getName());}
    @GetMapping("/teachers") public Object teachers() {return access.directory();}
    @PostMapping("/teachers") public Object teacher(@RequestBody JsonNode b,Authentication a) {return access.teacher(null,b,a.getName());}
    @PutMapping("/teachers/{id}") public Object teacher(@PathVariable String id,@RequestBody JsonNode b,Authentication a) {return access.teacher(id,b,a.getName());}
    @PostMapping("/teachers/sync") public Object sync(Authentication a) {return access.syncAll(a.getName());}
    @PostMapping("/grants") public Object grant(@RequestBody JsonNode b,Authentication a) {return access.grant(null,b,a.getName());}
    @PutMapping("/grants/{id}") public Object grant(@PathVariable String id,@RequestBody JsonNode b,Authentication a) {return access.grant(id,b,a.getName());}
    @DeleteMapping("/grants/{id}") public void revoke(@PathVariable String id,@RequestParam long revision,Authentication a) {access.revoke(id,revision,a.getName());}
    @PostMapping("/grants/clear") public Object clear(@RequestBody JsonNode b,Authentication a) {return access.clear(b,a.getName());}
    @GetMapping("/me") public Object me(Authentication a) {return access.profile(a.getName());}
    @PutMapping("/me") public Object me(@RequestBody JsonNode b,Authentication a) {return access.profile(b,a.getName());}
    @GetMapping("/me/alerts") public Object alerts(Authentication a,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {return access.alerts(a.getName(),offset,limit);}
    @PostMapping("/me/alerts/{id}/read") public Object read(@PathVariable String id,Authentication a) {return access.readAlert(id,a.getName());}
    @GetMapping("/exit-requests") public Object exits(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {return exits.list(offset,limit);}
    @PostMapping("/exit-requests/{id}/decision") public Object decide(@PathVariable String id,@RequestBody JsonNode b,Authentication a) {return exits.decide(id,b,a.getName());}
}
