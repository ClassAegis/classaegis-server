package io.github.classaegis.server.operations;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/ops/automation")
public class AutomationController {
    private final AutomationService automation;
    public AutomationController(AutomationService automation) { this.automation=automation; }

    @GetMapping("/rules") public Object rules() { return automation.rules(); }
    @PostMapping("/rules") public Object add(@RequestBody JsonNode body,Authentication auth) {
        return automation.save(null,body,auth.getName());
    }
    @PutMapping("/rules/{id}") public Object edit(@PathVariable String id,@RequestBody JsonNode body,Authentication auth) {
        return automation.save(id,body,auth.getName());
    }
    @GetMapping("/runs") public Object runs(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {
        return automation.runs(offset,limit);
    }
    @PostMapping("/runs/{id}/cancel") public Object cancel(@PathVariable String id,Authentication auth) {
        return automation.cancel(id,auth.getName());
    }
    @GetMapping("/teacher/runs") public Object teacherRuns(Authentication auth) {
        return automation.teacherRuns(auth.getName());
    }
    @PostMapping("/teacher/runs/{id}/cancel") public Object teacherCancel(@PathVariable String id,Authentication auth) {
        return automation.teacherCancel(id,auth.getName());
    }
}
