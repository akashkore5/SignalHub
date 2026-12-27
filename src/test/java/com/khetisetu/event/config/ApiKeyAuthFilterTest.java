package com.khetisetu.event.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.PrintWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * A browser's CORS preflight (OPTIONS) never carries the app's custom X-API-Key header - that
 * used to make this filter 401 every preflight before it ever reached Spring MVC's CORS
 * handling, which is why the admin dashboard saw every single endpoint fail with a CORS error
 * even though the backend itself (reachable directly via curl, which never preflights) was
 * perfectly healthy. These pin that OPTIONS always passes through untouched, while the actual
 * key check still guards real requests.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApiKeyAuthFilterTest {

    @Mock private HttpServletRequest request;
    @Mock private HttpServletResponse response;
    @Mock private FilterChain filterChain;
    @Mock private PrintWriter writer;

    private final ApiKeyAuthFilter filter = new ApiKeyAuthFilter();

    private void withKeys() {
        ReflectionTestUtils.setField(filter, "internalApiKey", "test-internal-key");
        ReflectionTestUtils.setField(filter, "agentAdminKey", "test-admin-key");
    }

    @Test
    void optionsRequestAlwaysPassesThroughRegardlessOfApiKey() throws Exception {
        withKeys();
        when(request.getMethod()).thenReturn("OPTIONS");
        when(request.getRequestURI()).thenReturn("/api/agent/admin/agents");
        when(request.getHeader("X-API-Key")).thenReturn(null);

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void getRequestWithoutKeyIsStillRejected() throws Exception {
        withKeys();
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/agent/admin/agents");
        when(request.getHeader("X-API-Key")).thenReturn(null);
        when(response.getWriter()).thenReturn(writer);

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        verify(filterChain, never()).doFilter(request, response);
    }

    @Test
    void getRequestWithCorrectAdminKeyPassesThrough() throws Exception {
        withKeys();
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/agent/admin/agents");
        when(request.getHeader("X-API-Key")).thenReturn("test-admin-key");

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void healthIsTheOnlyOpenAgentPath() throws Exception {
        withKeys();
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/agent/health");
        // No X-API-Key header stubbed at all - this path isn't gated, so the filter must
        // never even ask for one.

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void chatWithoutKeyIsRejected() throws Exception {
        withKeys();
        when(request.getMethod()).thenReturn("POST");
        when(request.getRequestURI()).thenReturn("/api/agent/chat");
        when(request.getHeader("X-API-Key")).thenReturn(null);
        when(response.getWriter()).thenReturn(writer);

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        verify(filterChain, never()).doFilter(request, response);
    }

    @Test
    void knowledgeWriteWithInternalKeyPassesThrough() throws Exception {
        withKeys();
        when(request.getMethod()).thenReturn("DELETE");
        when(request.getRequestURI()).thenReturn("/api/agent/knowledge/abc");
        when(request.getHeader("X-API-Key")).thenReturn("test-internal-key");

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        verify(response, never()).setStatus(anyInt());
    }
}
