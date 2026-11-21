package io.github.classaegis.server.operations;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.common.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;
import java.util.function.Function;

@Service
public class SchoolCalendar {
    private static final String COLUMNS = "id, DATE_FORMAT(calendar_date,'%Y-%m-%d') AS date, name, kind AS type, source_day, start_time, end_time, note, revision";
    private final OpsSupport ops;
    private final AuditService audit;

    public SchoolCalendar(OpsSupport ops, AuditService audit) {
        this.ops = ops;
        this.audit = audit;
    }

    public List<Map<String, Object>> list() {
        return ops.db.list("SELECT " + COLUMNS + " FROM school_calendar WHERE school_id=? ORDER BY calendar_date", ops.school.id());
    }

    Map<String, Object> on(LocalDate date) {
        return ops.db.one("SELECT " + COLUMNS + " FROM school_calendar WHERE school_id=? AND calendar_date=?", ops.school.id(), date);
    }

    Function<LocalDate,Map<String,Object>> scheduleDates() {
        var dates = new HashMap<LocalDate, Map<String,Object>>();
        for (var row : list()) dates.put(LocalDate.parse(Db.str(row,"date")),row);
        return dates::get;
    }

    @Transactional
    public Map<String, Object> save(String id, JsonNode body, String actor) {
        var date = parseDate(OpsSupport.text(body, "date", 10));
        var name = OpsSupport.text(body, "name", 80);
        var type = OpsSupport.text(body, "type", 10);
        var note = OpsSupport.text(body, "note", 400, true);
        if (!Set.of("HOLIDAY", "MAKEUP", "EXAM", "CUSTOM").contains(type)) throw ApiException.invalid("安排类型无效");
        Integer sourceDay = "MAKEUP".equals(type) ? OpsSupport.integer(body, "sourceDay", 1, 7) : null;
        String start = null;
        String end = null;
        if (Set.of("EXAM", "CUSTOM").contains(type)) {
            start = OpsSupport.text(body, "start", 5);
            end = OpsSupport.text(body, "end", 5);
            if (TimetablePolicy.minutes(start) >= TimetablePolicy.minutes(end)) throw ApiException.invalid("结束时间必须晚于开始时间");
        }

        ops.lockSchool();
        if (id != null) OpsSupport.revision(require(id), body);
        var existing = on(date);
        if (existing != null && !Db.str(existing, "id").equals(id)) {
            throw new ApiException(409, "E_CALENDAR_DATE_CONFLICT", "同一天已有安排，请编辑原记录");
        }
        if (id == null) {
            if (ops.db.count("SELECT COUNT(*) FROM school_calendar WHERE school_id=?", ops.school.id()) >= 3660) throw ApiException.invalid("校历最多保存 3660 条安排");
            id = Db.id();
            ops.db.update("INSERT INTO school_calendar (id,school_id,calendar_date,name,kind,source_day,start_time,end_time,note) VALUES (?,?,?,?,?,?,?,?,?)",
                id, ops.school.id(), date, name, type, sourceDay, start, end, note);
        } else {
            ops.db.update("UPDATE school_calendar SET calendar_date=?,name=?,kind=?,source_day=?,start_time=?,end_time=?,note=?,revision=revision+1 WHERE school_id=? AND id=?",
                date, name, type, sourceDay, start, end, note, ops.school.id(), id);
        }
        audit.record(actor, "CALENDAR_SAVE", id, "SUCCESS");
        reschedule();
        return require(id);
    }

    @Transactional
    public void delete(String id, long revision, String actor) {
        ops.lockSchool();
        if (Db.num(require(id), "revision") != revision) throw new ApiException(409, "E_REVISION_CONFLICT", "数据已修改，请刷新后再试");
        ops.db.update("DELETE FROM school_calendar WHERE school_id=? AND id=?", ops.school.id(), id);
        audit.record(actor, "CALENDAR_DELETE", id, "SUCCESS");
        reschedule();
    }

    private void reschedule() {
        var dates = scheduleDates();
        long now = Db.now();
        for (var row : ops.db.list("SELECT id,definition,next_run_at FROM control_schedule WHERE school_id=? AND enabled=TRUE ORDER BY id FOR UPDATE", ops.school.id())) {
            var definition = ops.json.read(Db.str(row,"definition"));
            if (!definition.path("followCalendar").asBoolean(true)) continue;
            long due = row.get("next_run_at")==null ? Long.MAX_VALUE : Db.num(row,"next_run_at");
            long after = due >= now - 300000 && due <= now ? due - 1 : now;
            Long next = SchedulePolicy.next(definition,after,dates);
            ops.db.update("UPDATE control_schedule SET next_run_at=? WHERE id=?",next,Db.str(row,"id"));
        }
    }

    private Map<String, Object> require(String id) {
        var row = ops.db.one("SELECT " + COLUMNS + " FROM school_calendar WHERE school_id=? AND id=? FOR UPDATE", ops.school.id(), id);
        if (row == null) throw new ApiException(404, "E_NOT_FOUND", "校历安排不存在");
        return row;
    }

    private static LocalDate parseDate(String value) {
        try {
            var date = LocalDate.parse(value);
            if (date.getYear() < 1000 || date.getYear() > 9999) throw ApiException.invalid("日期超出范围");
            return date;
        } catch (DateTimeParseException e) {
            throw ApiException.invalid("日期无效");
        }
    }
}
