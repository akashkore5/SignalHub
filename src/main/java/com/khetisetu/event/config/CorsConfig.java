package com.khetisetu.event.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * CORS for /api/agent/admin/** - the khetisetu admin dashboard's own API calls. Unlike
 * AgentController's public chat/health endpoints (intentionally origins = "*" for the
 * anonymous-facing chat console), these are the management endpoints the admin UI calls with
 * the shared X-API-Key, so origins are restricted to where that UI actually runs.
 *
 * <p>Without this, every browser-based call from the admin dashboard fails at the CORS
 * preflight stage regardless of how correct the API key is - curl/server-to-server calls never
 * hit this at all, which is why the backend can look perfectly healthy while the admin UI sees
 * every single endpoint error out.</p>
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/agent/admin/**")
                .allowedOrigins("https://khetisetu.com", "https://www.khetisetu.com", "http://localhost:3000", "http://localhost:3001")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("X-API-Key", "Content-Type")
                .maxAge(3600);
    }
}
