package io.github.classaegis.server.auth;

import io.github.classaegis.server.SpProperties;
import io.github.classaegis.server.common.Db;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
public class Bootstrap implements ApplicationRunner {
    private final Db db; private final SpProperties props; private final Environment env;
    private final PasswordEncoder passwords; private final TransactionTemplate tx;
    public Bootstrap(Db db, SpProperties props, Environment env, PasswordEncoder passwords, TransactionTemplate tx) {
        this.db = db; this.props = props; this.env = env; this.passwords = passwords; this.tx = tx;
    }
    @Override public void run(ApplicationArguments args) throws Exception {
        if (!props.schoolCode().matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalStateException("invalid school code");
        tx.executeWithoutResult(s -> {
            var existing = db.one("SELECT * FROM school LIMIT 1");
            if (existing != null && !props.schoolCode().equals(Db.str(existing, "code"))) throw new IllegalStateException("database belongs to another school");
            if (existing == null) db.update("INSERT INTO school(id,code,name,created_at) VALUES(?,?,?,?)", Db.id(), props.schoolCode(), props.schoolName(), Db.now());
            if (db.one("SELECT id FROM cloud_binding WHERE id=1") == null)
                db.update("INSERT INTO cloud_binding(id,installation_id,register_request_id) VALUES(1,?,?)", Db.id(), Db.id());
        });
        if (args.containsOption("init-admin")) {
            String username = env.getRequiredProperty("sp.admin-username");
            String password = Files.readString(Path.of(env.getRequiredProperty("sp.admin-password-file"))).strip();
            if (!username.matches("[A-Za-z0-9_.-]{3,64}") || password.length() < 12 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) throw new IllegalArgumentException("admin username or password length invalid (min 12 chars, max 72 UTF-8 bytes)");
            tx.executeWithoutResult(s -> {
                if (db.count("SELECT COUNT(*) FROM sys_user") != 0) throw new IllegalStateException("administrator already initialized");
                String school = Db.str(db.one("SELECT id FROM school WHERE code=?", props.schoolCode()), "id");
                db.update("INSERT INTO sys_user(id,school_id,username,password_hash,display_name,role,created_at) VALUES(?,?,?,?,?,'ADMIN',?)", Db.id(), school, username, passwords.encode(password), username, Db.now());
            });
        }
    }
}
