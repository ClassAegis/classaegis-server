package io.github.classaegis.server.campus;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.*;
import java.nio.charset.StandardCharsets;
import io.github.classaegis.server.common.RequestIdentity;

/** JSON 限额也覆盖 chunked 请求，避免解析诊断报告前分配无界内存。 */
@Component
public class CampusBodyLimit extends OncePerRequestFilter {
    private static final int MAX=1024*1024;
    @Override protected boolean shouldNotFilter(HttpServletRequest r) {
        String p=r.getRequestURI();
        if(RequestIdentity.listeningUpload(r) || RequestIdentity.resourceUpload(r)) return true;
        return !("POST".equals(r.getMethod()) || "PUT".equals(r.getMethod())) ||
            !(p.startsWith("/api/v1/ops/") || p.startsWith("/api/v1/device-channel/") || p.startsWith("/api/v1/notifications") ||
              p.startsWith("/api/v1/notification-templates/") || p.startsWith("/api/v1/device-configurations/"));
    }
    @Override protected void doFilterInternal(HttpServletRequest r,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
        if(r.getContentLengthLong()>MAX) { reject(response); return; }
        byte[] data=r.getInputStream().readNBytes(MAX+1);
        if(data.length>MAX) { reject(response); return; }
        chain.doFilter(new HttpServletRequestWrapper(r) {
            @Override public ServletInputStream getInputStream() {
                var input=new ByteArrayInputStream(data);
                return new ServletInputStream() {
                    public int read() { return input.read(); }
                    public int read(byte[] bytes,int off,int len) { return input.read(bytes,off,len); }
                    public boolean isFinished() { return input.available()==0; }
                    public boolean isReady() { return true; }
                    public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("synchronous JSON only"); }
                };
            }
            @Override public BufferedReader getReader() { return new BufferedReader(new InputStreamReader(getInputStream(),StandardCharsets.UTF_8)); }
        },response);
    }
    private void reject(HttpServletResponse response) throws IOException {
        response.setStatus(413); response.setContentType("application/json");
        response.getWriter().write("{\"code\":\"E_PAYLOAD_TOO_LARGE\",\"message\":\"maximum JSON body is 1MiB\"}");
    }
}
