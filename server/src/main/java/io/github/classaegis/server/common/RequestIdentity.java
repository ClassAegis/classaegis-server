package io.github.classaegis.server.common;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import io.github.classaegis.server.command.CommandPolicy;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdentity extends OncePerRequestFilter {
    public static final int RESOURCE_UPLOAD_MAX=32*1024*1024;
    public static boolean resourceUpload(HttpServletRequest request) {
        return "POST".equals(request.getMethod()) && "/api/v1/ops/resource-cache/files".equals(request.getRequestURI())
            && "application/octet-stream".equalsIgnoreCase(request.getContentType());
    }
    public static boolean listeningUpload(HttpServletRequest request) {
        return "POST".equals(request.getMethod()) && "/api/v1/ops/listening-audio".equals(request.getRequestURI())
            && "audio/wav".equalsIgnoreCase(request.getContentType());
    }

    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
        String id=request.getHeader("X-Ocm-Request-Id");
        if(id==null || !id.matches("[a-zA-Z0-9-]{1,64}")) id=Db.id();
        request.setAttribute("sp.requestId",id); response.setHeader("X-Ocm-Request-Id",id);
        boolean audioUpload=listeningUpload(request);
        int max=audioUpload?CommandPolicy.LISTENING_LIMIT:resourceUpload(request)?RESOURCE_UPLOAD_MAX:1048576;
        if(request.getContentLengthLong()>max) {
            response.setStatus(413); response.setContentType("application/json");
            String message="request exceeds "+max+" bytes";
            response.getWriter().write("{\"code\":\"E_INVALID_PAYLOAD\",\"message\":\""+message+"\",\"requestId\":\""+id+"\"}"); return;
        }
        chain.doFilter(request,response);
    }
}
