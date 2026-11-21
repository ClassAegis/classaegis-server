package io.github.classaegis.server.operations;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/ops/calendar")
public class SchoolCalendarController {
    private final SchoolCalendar calendar;

    public SchoolCalendarController(SchoolCalendar calendar) {
        this.calendar = calendar;
    }

    @GetMapping
    public Object list() {
        return calendar.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Object create(@RequestBody JsonNode body, Authentication auth) {
        return calendar.save(null, body, auth.getName());
    }

    @PutMapping("/{id}")
    public Object update(@PathVariable String id, @RequestBody JsonNode body, Authentication auth) {
        return calendar.save(id, body, auth.getName());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id, @RequestParam long revision, Authentication auth) {
        calendar.delete(id, revision, auth.getName());
    }
}
