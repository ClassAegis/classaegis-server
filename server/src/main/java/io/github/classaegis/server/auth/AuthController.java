package io.github.classaegis.server.auth;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.common.Db;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final Db db; private final SchoolContext school; private final PasswordEncoder passwords;
    private final JwtEncoder encoder; private final AuditService audit;
    private final String dummyHash;
    public AuthController(Db db, SchoolContext school, PasswordEncoder passwords, JwtEncoder encoder, AuditService audit) {
        this.db = db; this.school = school; this.passwords = passwords; this.encoder = encoder; this.audit = audit;
        dummyHash = passwords.encode(Db.id());
    }
    public record Login(@NotBlank @Size(max=64) String username, @NotBlank @Size(max=72) String password) {}
    @PostMapping("/login") public Map<String,Object> login(@Valid @RequestBody Login body) {
        if(body.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72) throw ApiException.auth();
        var row = db.one("SELECT * FROM sys_user WHERE username=? AND school_id=? AND enabled=TRUE", body.username(), school.id());
        boolean valid = passwords.matches(body.password(), row == null ? dummyHash : Db.str(row,"password_hash"));
        if (row == null || !valid) { audit.record("anonymous", "LOGIN", "session", "DENIED"); throw ApiException.auth(); }
        Instant now = Instant.now(); String id = Db.str(row,"id");
        var claims = JwtClaimsSet.builder().issuer("classaegis-sp-admin").subject(id).issuedAt(now).expiresAt(now.plusSeconds(3600))
            .claim("schoolId", school.id()).claim("roles", List.of(Db.str(row,"role"))).build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        audit.record(id, "LOGIN", "session", "SUCCESS");
        return Map.of("accessToken", token, "expiresAt", now.plusSeconds(3600).toEpochMilli(), "role", Db.str(row,"role"));
    }
}
