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
 * Protects every /api/v1/** and /api/agent/** endpoint with an X-API-Key header check; the
 * only exception is GET /api/agent/health, which carries no data and is used by uptime probes.
 *
 * <p>Callers are services, never browsers: the khetisetu backend attaches the key server-side
 * and gates the admin console behind its own JWT (/api/admin/agent/**). Until 2026-12-27
 * chat, query, conversations and the knowledge base (POST/DELETE) were open on the public
 * hostname, so anyone could spend the LLM quota or edit the RAG corpus.</p>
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
        // A browser's CORS preflight never carries the app's custom X-API-Key header (that's
        // the whole point of Access-Control-Request-Headers: it only announces what the real
        // request will send) - rejecting OPTIONS here with 401 short-circuits the request
        // before it ever reaches Spring MVC's CORS handling, so every browser-based caller sees
        // a CORS failure on every single admin endpoint regardless of how correct its API key
        // is. Preflight carries no credentials and triggers no state change, so it's safe to
        // always let through; CorsConfig still decides whether the browser accepts the result.
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String requestPath = request.getRequestURI();

        boolean isV1 = requestPath.startsWith("/api/v1/");
        boolean isAgentAdmin = requestPath.startsWith("/api/agent/admin/");
        boolean isAgent = requestPath.startsWith("/api/agent/") && !requestPath.equals("/api/agent/health");
        if (isV1 || isAgentAdmin || isAgent) {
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
