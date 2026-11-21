package io.github.classaegis.server.common;

public class ApiException extends RuntimeException {
    public final int status;
    public final String code;
    public ApiException(int status, String code, String message) { super(message); this.status = status; this.code = code; }
    public static ApiException invalid(String message) { return new ApiException(400, "E_INVALID_PAYLOAD", message); }
    public static ApiException denied() { return new ApiException(403, "E_SCOPE_DENIED", "resource outside current scope"); }
    public static ApiException auth() { return new ApiException(401, "E_AUTH_FAILED", "invalid credentials"); }
}
