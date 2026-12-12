package com.mudson.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * Requires a valid app-issued JWT (see JwtService) on every request except the public ones.
 * On success the token's subject (username) is exposed as the request attribute USERNAME_ATTRIBUTE.
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    public static final String USERNAME_ATTRIBUTE = "auth.username";
    public static final String TOKEN_ATTRIBUTE = "auth.token";

    /** "METHOD path" pairs that need no token. */
    private static final Set<String> PUBLIC_ENDPOINTS = Set.of(
            "POST /api/auth/login",
            "POST /api/accounts"      // sign-up
    );

    private final JwtService jwtService;

    public JwtAuthFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return PUBLIC_ENDPOINTS.contains(request.getMethod() + " " + path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Missing or invalid Authorization header");
            return;
        }
        String token = authHeader.substring(7);
        var claims = jwtService.verify(token);
        if (claims.isEmpty()) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Invalid or expired token");
            return;
        }
        request.setAttribute(USERNAME_ATTRIBUTE, claims.get().getSubject());
        request.setAttribute(TOKEN_ATTRIBUTE, token);
        chain.doFilter(request, response);
    }
}
