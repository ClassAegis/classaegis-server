package io.github.classaegis.server.common;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 显式 SQL 用于跨表事务与队列抢占；设备只读映射使用 MyBatis-Plus。 */
@Component
public class Db {
    public final JdbcTemplate jdbc;
    public Db(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public int update(String sql, Object... args) { return jdbc.update(sql, args); }
    public List<Map<String,Object>> list(String sql, Object... args) { return jdbc.queryForList(sql, args); }
    public Map<String,Object> one(String sql, Object... args) {
        var rows = list(sql, args); return rows.isEmpty() ? null : rows.get(0);
    }
    public long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    public static String id() { return UUID.randomUUID().toString(); }
    public static long now() { return System.currentTimeMillis(); }
    public static String str(Map<String,Object> row, String key) { var value = row.get(key); return value == null ? "" : value.toString(); }
    public static long num(Map<String,Object> row, String key) { return ((Number)row.get(key)).longValue(); }
}
