package io.github.classaegis.server.campus;

import java.util.regex.Pattern;

public final class DiagnosticPrivacy {
    private DiagnosticPrivacy() {}
    private static final Pattern SECRET=Pattern.compile("(?im)(?<![a-z0-9_])([\"']?(?:authorization|(?:set-)?cookie|[a-z_]*(?:token|password|secret|api[_-]?key))[\"']?\\s*[:=]\\s*)(?:\"[^\"\\r\\n]*\"|'[^'\\r\\n]*'|[^\\r\\n,}&]+)");
    private static final Pattern BEARER=Pattern.compile("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9+/_.=-]+");
    private static final Pattern QUERY=Pattern.compile("(?i)([?&](?:token|password|secret|key|access_token|refresh_token)=)[^&\\s]+");
    public static String redact(String value) {
        return QUERY.matcher(BEARER.matcher(SECRET.matcher(value).replaceAll("$1[REDACTED]")).replaceAll("$1 [REDACTED]")).replaceAll("$1[REDACTED]");
    }
}
