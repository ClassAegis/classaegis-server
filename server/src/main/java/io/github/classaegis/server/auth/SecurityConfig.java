package io.github.classaegis.server.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import io.github.classaegis.server.common.Db;
import io.github.classaegis.server.common.Json;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import javax.crypto.spec.SecretKeySpec;
import java.util.Map;
import java.util.List;
import java.util.UUID;

@Configuration
public class SecurityConfig {
    @Bean PasswordEncoder passwords() { return new BCryptPasswordEncoder(12); }
    @Bean JwtEncoder encoder(Secrets secrets) { return new NimbusJwtEncoder(new ImmutableSecret<>(secrets.jwtKey())); }
    @Bean JwtDecoder decoder(Secrets secrets) {
        var decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(secrets.jwtKey(), "HmacSHA256")).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer("classaegis-sp-admin"));
        return decoder;
    }
    @Bean SecurityFilterChain security(HttpSecurity http, Json json, Db db, SchoolContext school) throws Exception {
        var authorities = new JwtGrantedAuthoritiesConverter(); authorities.setAuthoritiesClaimName("roles"); authorities.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            if (!school.id().equals(jwt.getClaimAsString("schoolId"))) return List.of();
            var account = db.one("SELECT role FROM sys_user WHERE id=? AND school_id=? AND enabled=TRUE", jwt.getSubject(), school.id());
            if (account == null) return List.of();
            String role = "ROLE_" + Db.str(account, "role");
            return authorities.convert(jwt).stream().filter(authority -> authority.getAuthority().equals(role)).toList();
        });
        http.csrf(c -> c.disable()).sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/api/v1/auth/login", "/api/v1/devices/activate", "/api/v1/agent/version", "/internal/mqtt/**", "/actuator/health").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/", "/index.html", "/assets/**").permitAll()
                .requestMatchers("/api/v1/devices/*/pending-commands", "/api/v1/devices/*/credentials/rotate").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/device-channel/*/configuration/sync", "/api/v1/device-channel/*/notification-events", "/api/v1/device-channel/*/diagnostic-reports").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/device-channel/*/extensions/reports", "/api/v1/device-channel/*/extensions/command-receipts", "/api/v1/device-channel/*/extensions/activation/*", "/api/v1/device-channel/*/extensions/exit-requests", "/api/v1/device-channel/*/extensions/exit-requests/*/consume").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/device-channel/*/extensions/assets", "/api/v1/device-channel/*/extensions/assets/*/download").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/device-channel/*/listening-audio/*", "/api/v1/device-channel/*/resource-cache/*").permitAll()
                .requestMatchers("/api/v1/device-channel/**").denyAll()
                .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/ops/storage", "/api/v1/ops/storage/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/ops/extensions/teachers", "/api/v1/ops/extensions/teachers/**", "/api/v1/ops/extensions/grants", "/api/v1/ops/extensions/grants/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/ops/extensions/me", "/api/v1/ops/extensions/me/**").hasAnyRole("ADMIN", "OPERATOR", "AUDITOR")
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/ops/work-orders/repair-device/*").hasRole("TEACHER")
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/ops/automation/teacher/runs").hasRole("TEACHER")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/ops/automation/teacher/runs/*/cancel").hasRole("TEACHER")
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/ops/work-orders", "/api/v1/ops/work-orders/*", "/api/v1/ops/work-orders/*/photos/*").hasAnyRole("ADMIN", "OPERATOR", "AUDITOR", "TEACHER")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/ops/work-orders", "/api/v1/ops/work-orders/*/transitions").hasAnyRole("ADMIN", "OPERATOR", "TEACHER")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/ops/extensions/exit-requests/*/decision").hasAnyRole("ADMIN", "OPERATOR", "AUDITOR")
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/ops/**").hasAnyRole("ADMIN", "OPERATOR", "AUDITOR")
                .requestMatchers("/api/v1/ops/**").hasAnyRole("ADMIN", "OPERATOR")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/device-groups", "/api/v1/device-groups/devices/*").hasAnyRole("ADMIN", "OPERATOR")
                .requestMatchers(org.springframework.http.HttpMethod.PATCH, "/api/v1/device-groups/*").hasAnyRole("ADMIN", "OPERATOR")
                .requestMatchers(org.springframework.http.HttpMethod.PUT, "/api/v1/device-groups/devices/*").hasAnyRole("ADMIN", "OPERATOR")
                .requestMatchers(org.springframework.http.HttpMethod.DELETE, "/api/v1/device-groups/*").hasAnyRole("ADMIN", "OPERATOR")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/commands", "/api/v1/commands/*/retry").hasAnyRole("ADMIN", "OPERATOR")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/notifications", "/api/v1/device-configurations/**", "/api/v1/diagnostics/devices/*/requests").hasAnyRole("ADMIN", "OPERATOR")
                .requestMatchers(org.springframework.http.HttpMethod.PUT, "/api/v1/notification-templates/*").hasAnyRole("ADMIN", "OPERATOR")
                .requestMatchers("/api/v1/**", "/ws").hasAnyRole("ADMIN", "OPERATOR", "AUDITOR")
                .anyRequest().denyAll())
            .oauth2ResourceServer(o -> o
                .bearerTokenResolver(r -> {
                    String path = r.getRequestURI();
                    // 设备凭据由设备服务验证，不能送入管理员 JWT 解码器。
                    if (path.startsWith("/internal/") || path.startsWith("/api/v1/device-channel/") || path.equals("/api/v1/devices/activate") || path.endsWith("/pending-commands") || path.endsWith("/credentials/rotate")) return null;
                    return new org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver().resolve(r);
                })
                .jwt(j -> j.jwtAuthenticationConverter(converter))
                .authenticationEntryPoint((r, response, e) -> {
                    response.setStatus(401); response.setContentType("application/json");
                    response.getWriter().write(json.write(Map.of("code", "E_AUTH_FAILED", "message", "invalid administrator credentials", "requestId", UUID.randomUUID().toString())));
                }))
            .exceptionHandling(e -> e.accessDeniedHandler((r, response, ex) -> {
                response.setStatus(403); response.setContentType("application/json");
                response.getWriter().write(json.write(Map.of("code", "E_SCOPE_DENIED", "message", "permission denied", "requestId", UUID.randomUUID().toString())));
            }));
        return http.build();
    }
}
