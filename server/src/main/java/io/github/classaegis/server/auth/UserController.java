package io.github.classaegis.server.auth;
import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.common.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController
@RequestMapping("/api/v1/admin/users")
public class UserController {
    private final Db db; private final SchoolContext school; private final PasswordEncoder passwords; private final AuditService audit;
    public UserController(Db db,SchoolContext school,PasswordEncoder passwords,AuditService audit) { this.db=db; this.school=school; this.passwords=passwords; this.audit=audit; }
    public record Create(@Pattern(regexp="[A-Za-z0-9_.-]{3,64}") @NotNull String username,@Size(min=12,max=72) @NotNull String password,@Pattern(regexp="ADMIN|OPERATOR|AUDITOR|TEACHER") @NotNull String role) {}
    @PostMapping @Transactional public Object create(@Valid @RequestBody Create b,Authentication auth) {
        if(b.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72) throw ApiException.invalid("password exceeds 72 UTF-8 bytes");
        String id=Db.id(); db.update("INSERT INTO sys_user(id,school_id,username,password_hash,display_name,role,created_at) VALUES(?,?,?,?,?,?,?)",id,school.id(),b.username(),passwords.encode(b.password()),b.username(),b.role(),Db.now());
        audit.record(auth.getName(),"USER_CREATE",id,"SUCCESS"); return Map.of("id",id,"username",b.username(),"role",b.role());
    }
    @GetMapping public Object list() { return db.list("SELECT id,username,display_name,role,enabled FROM sys_user WHERE school_id=? ORDER BY username",school.id()); }
    public record Update(@Size(min=1,max=128) String displayName,@Size(min=12,max=72) String password,@Pattern(regexp="ADMIN|OPERATOR|AUDITOR|TEACHER") String role,Boolean enabled) {}
    @PatchMapping("/{id}") @Transactional public Object update(@PathVariable String id,@Valid @RequestBody Update body,Authentication auth) {
        var row=db.one("SELECT * FROM sys_user WHERE id=? AND school_id=?",id,school.id());
        if(row==null) throw new ApiException(404,"E_USER_NOT_FOUND","user not found");
        if(body.enabled()!=null && !body.enabled() && auth.getName().equals(id)) throw ApiException.invalid("cannot disable current user");
        if(body.password()!=null && body.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72) throw ApiException.invalid("password exceeds 72 UTF-8 bytes");
        String display=body.displayName()==null?Db.str(row,"display_name"):body.displayName().trim();
        if(display.isBlank()) throw ApiException.invalid("displayName must not be blank");
        String role=body.role()==null?Db.str(row,"role"):body.role();
        boolean enabled=body.enabled()==null?Boolean.TRUE.equals(row.get("enabled")):body.enabled();
        if(body.password()!=null) db.update("UPDATE sys_user SET display_name=?,role=?,enabled=?,password_hash=? WHERE id=? AND school_id=?",display,role,enabled,passwords.encode(body.password()),id,school.id());
        else db.update("UPDATE sys_user SET display_name=?,role=?,enabled=? WHERE id=? AND school_id=?",display,role,enabled,id,school.id());
        audit.record(auth.getName(),"USER_UPDATE",id,"SUCCESS"); return db.one("SELECT id,username,display_name,role,enabled FROM sys_user WHERE id=?",id);
    }
}
