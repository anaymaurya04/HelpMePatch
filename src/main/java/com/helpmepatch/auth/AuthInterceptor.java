package com.helpmepatch.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

@Component
public class AuthInterceptor implements HandlerInterceptor {
    private final JwtService jwt;

    public AuthInterceptor(JwtService jwt) {
        this.jwt = jwt;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                             Object handler) throws IOException {
        String path = request.getRequestURI();
        if (isPublic(path)) {
            return true;
        }
        String token = bearer(request);
        if (token == null && path.matches("/api/runs/[^/]+/events")) {
            token = request.getParameter("t");
        }
        if (token == null) {
            write401(response);
            return false;
        }
        try {
            JwtClaims claims = jwt.verify(token);
            RequestContext.set(new RequestContext.Values(
                claims.sessionId(), claims.role(), claims.actor()));
            return true;
        } catch (InvalidTokenException e) {
            write401(response);
            return false;
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        RequestContext.clear();
    }

    private static boolean isPublic(String path) {
        return path.equals("/api/auth/switch-role")
            || path.equals("/healthz")
            || path.equals("/warmup");
    }

    private static String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            return null;
        }
        return header.substring(7);
    }

    private static void write401(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write(
            "{\"error\":\"UNAUTHORIZED\",\"message\":\"Missing or invalid token.\"}");
    }
}
