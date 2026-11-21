package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.*;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class OperationsPolicyTest {
    final Json json=new Json(new JsonMapper());
    @Test void scheduleUsesCampusTimeSkipsGapsAndDoesNotRepeatOverlap() {
        var d=json.read("{\"type\":\"DEVICE_INFO\",\"payload\":{},\"deviceIds\":[\"11111111-1111-1111-1111-111111111111\"],\"validSeconds\":60,\"zone\":\"America/New_York\",\"time\":\"02:30\",\"days\":[7],\"startDate\":\"2026-03-01\",\"endDate\":\"2026-11-30\"}");
        SchedulePolicy.validate(d);
        assertThat(Instant.ofEpochMilli(SchedulePolicy.next(d,Instant.parse("2026-03-08T00:00:00Z").toEpochMilli())).toString()).isEqualTo("2026-03-15T06:30:00Z");
        d=json.read(d.toString().replace("02:30","01:30"));
        assertThat(Instant.ofEpochMilli(SchedulePolicy.next(d,Instant.parse("2026-11-01T05:30:00Z").toEpochMilli())).toString()).isEqualTo("2026-11-08T06:30:00Z");
    }
    @Test void teachersCannotOverlapAcrossDifferentBellSchedules() {
        var d=json.read("{\"name\":\"学期\",\"startDate\":\"2026-09-01\",\"endDate\":\"2027-01-01\",\"zone\":\"Asia/Shanghai\",\"profiles\":[{\"id\":\"a\",\"name\":\"小学\",\"periods\":[{\"id\":\"1\",\"name\":\"一\",\"start\":\"08:00\",\"end\":\"08:40\"}]},{\"id\":\"b\",\"name\":\"中学\",\"periods\":[{\"id\":\"2\",\"name\":\"一\",\"start\":\"08:30\",\"end\":\"09:10\"}]}],\"roomProfiles\":{\"r1\":\"a\",\"r2\":\"b\"},\"lessons\":[{\"roomId\":\"r1\",\"periodId\":\"1\",\"day\":1,\"subject\":\"语文\",\"teacher\":\"林老师\"},{\"roomId\":\"r2\",\"periodId\":\"2\",\"day\":1,\"subject\":\"语文\",\"teacher\":\"林老师\"}]}");
        assertThatThrownBy(()->TimetablePolicy.validate(d,Set.of("r1","r2"))).isInstanceOf(ApiException.class).hasMessageContaining("时间冲突");
    }
    @Test void xlsxRoundTripKeepsChineseAndEscapesAndRejectsInvalidArchives() {
        var rows=List.of(List.of("教室","星期","课节","科目","授课人"),List.of("一班 & <A>","周一","第一节","数学","林老师"));
        assertThat(TimetableWorkbook.read(TimetableWorkbook.write(rows))).isEqualTo(rows);
        assertThatThrownBy(()->TimetableWorkbook.read(new byte[800000])).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->TimetableWorkbook.read("invalid".getBytes())).isInstanceOf(ApiException.class);
    }
    @Test void missingAndStaleMetricsAreNotLowResourceOrHealthyEvidence() {
        long now=System.currentTimeMillis();
        assertThat(HealthService.evaluate(true,now,now,json.read("{}"),0)).isEmpty();
        assertThat(HealthService.evaluate(false,now-999999,now,json.read("{\"storageFreeMB\":0,\"memoryFreeMB\":0}"),0)).extracting(HealthService.Finding::code).containsExactly("OFFLINE");
        assertThat(HealthService.evaluate(true,now,now,json.read("{\"storageFreeMB\":100,\"memoryFreeMB\":100}"),3)).hasSize(3);
    }
}
