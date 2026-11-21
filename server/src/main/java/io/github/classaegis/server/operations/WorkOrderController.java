package io.github.classaegis.server.operations;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/ops/work-orders")
public class WorkOrderController {
    private final WorkOrderService orders;

    public WorkOrderController(WorkOrderService orders) {
        this.orders = orders;
    }

    @GetMapping
    public Object list(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String state,
                       @RequestParam(defaultValue = "0") int offset, @RequestParam(defaultValue = "20") int limit,
                       Authentication auth) {
        return orders.list(q, state, offset, limit, auth.getName());
    }

    @GetMapping("/assignees")
    public Object assignees(Authentication auth) {
        return orders.assignees(auth.getName());
    }

    @GetMapping("/repair-device/{id}")
    public Object repairDevice(@PathVariable String id, Authentication auth) {
        return orders.repairDevice(id, auth.getName());
    }

    @GetMapping("/{id}")
    public Object detail(@PathVariable String id, Authentication auth) {
        return orders.detail(id, auth.getName());
    }

    @GetMapping("/{id}/photos/{photoId}")
    public ResponseEntity<?> photo(@PathVariable String id, @PathVariable String photoId, Authentication auth) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.photo(id, photoId, auth.getName()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Object create(@RequestBody JsonNode body, Authentication auth) {
        return orders.create(body, auth.getName());
    }

    @PostMapping("/{id}/transitions")
    public Object move(@PathVariable String id, @RequestBody JsonNode body, Authentication auth) {
        return orders.move(id, body, auth.getName());
    }
}
