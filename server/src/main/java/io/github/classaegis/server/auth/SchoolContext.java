package io.github.classaegis.server.auth;

import io.github.classaegis.server.SpProperties;
import io.github.classaegis.server.common.Db;
import org.springframework.stereotype.Component;

@Component
public class SchoolContext {
    private final Db db;
    private final SpProperties props;
    public SchoolContext(Db db, SpProperties props) { this.db = db; this.props = props; }
    public String id() {
        var row = db.one("SELECT id FROM school WHERE code=?", props.schoolCode());
        if (row == null) throw new IllegalStateException("school not initialized");
        return Db.str(row, "id");
    }
    public String code() { return props.schoolCode(); }
}
