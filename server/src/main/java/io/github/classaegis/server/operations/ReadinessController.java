package io.github.classaegis.server.operations;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/ops")
public class ReadinessController {
    private final BatchApprovalService approvals;
    private final PreflightService preflight;

    public ReadinessController(BatchApprovalService approvals,PreflightService preflight) {
        this.approvals=approvals;
        this.preflight=preflight;
    }

    @GetMapping("/batch-approvals")
    public Object approvals(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit,Authentication auth) {
        return approvals.list(offset,limit,auth.getName());
    }

    @PostMapping("/batch-approvals")
    public Object request(@RequestBody JsonNode body,Authentication auth) {
        return approvals.request(body,auth.getName());
    }

    @PostMapping("/batch-approvals/{id}/review")
    public Object review(@PathVariable String id,@RequestBody JsonNode body,Authentication auth) {
        return approvals.review(id,body,auth.getName());
    }

    @GetMapping("/preflight")
    public Object preflight(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {
        return preflight.list(offset,limit);
    }

    @GetMapping("/preflight/{id}")
    public Object preflight(@PathVariable String id) {
        return preflight.detail(id);
    }

    @PostMapping("/preflight")
    public Object preflight(@RequestBody JsonNode body,Authentication auth) {
        return preflight.start(body,auth.getName());
    }

    @PostMapping("/preflight/{id}/work-order")
    public Object report(@PathVariable String id,@RequestBody JsonNode body,Authentication auth) {
        return preflight.report(id,body,auth.getName());
    }
}
