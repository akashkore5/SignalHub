package com.khetisetu.event.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Simple API key authentication filter for internal service-to-service communication.
 * Protects all /api/v1/** and /api/agent/admin/** endpoints with an X-API-Key header check.
 *
 * <p>This allows the main khetisetu backend (and the admin dashboard) to call event service
 * APIs securely without a full OAuth/JWT setup. /api/agent/admin/** is kept separate from the
 * rest of /api/agent/** (chat, health, knowledge base), which stays open for the existing
 * public chat console.</p>
 */
@Component
@Slf4j
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    private static final String API_KEY_HEADER = "X-API-Key";

    @Value("${api.internal.key:khetisetu-internal-api-key-2026}")
    private String internalApiKey;

    @Value("${agent.admin.key:${api.internal.key:khetisetu-internal-api-key-2026}}")
    private String agentAdminKey;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String requestPath = request.getRequestURI();

        boolean isV1 = requestPath.startsWith("/api/v1/");
        boolean isAgentAdmin = requestPath.startsWith("/api/agent/admin/");

        if (isV1 || isAgentAdmin) {
            String providedKey = request.getHeader(API_KEY_HEADER);
            String expectedKey = isAgentAdmin ? agentAdminKey : internalApiKey;

            if (providedKey == null || !providedKey.equals(expectedKey)) {
                log.warn("Unauthorized API access attempt to {} from {}", requestPath, request.getRemoteAddr());
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json");
                response.getWriter().write("{\"error\":\"Unauthorized\",\"message\":\"Invalid or missing API key\"}");
                return;
            }
        }

        filterChain.doFilter(request, response);
    }
}
