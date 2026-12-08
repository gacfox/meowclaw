package com.gacfox.meowclaw.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gacfox.meowclaw.service.a2a.A2AConfigService;
import com.gacfox.meowclaw.service.a2a.A2AConstants;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Pattern;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class A2AAuthenticationFilter extends OncePerRequestFilter {
    private static final Pattern AGENT_CARD = Pattern.compile("^/\\.well-known/([0-9]+)/agent-card\\.json$");
    private static final Pattern AGENT_RPC = Pattern.compile("^/a2a/agents/([0-9]+)/?$");

    private final A2AConfigService configService;
    private final ObjectMapper objectMapper;

    @Autowired
    public A2AAuthenticationFilter(A2AConfigService configService, ObjectMapper objectMapper) {
        this.configService = configService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (isNonCanonicalA2APath(path)) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        boolean agentEndpoint = AGENT_CARD.matcher(path).matches() || AGENT_RPC.matcher(path).matches();
        if (!agentEndpoint) {
            if (isReservedA2APath(request, path)) {
                response.sendError(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }
        if (!configService.isEnabled()) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        if (!configService.matchesApiKey(request.getHeader(A2AConstants.API_KEY_HEADER))) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getWriter(), Map.of(
                    "error", "unauthorized",
                    "message", "缺少或无效的 X-API-Key"));
            return;
        }
        request.setAttribute(A2AConstants.AUTHENTICATED_ATTRIBUTE, Boolean.TRUE);
        filterChain.doFilter(request, response);
    }

    private boolean isNonCanonicalA2APath(String path) {
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        boolean a2aRelated = lower.contains("well-known") || lower.startsWith("/a2a")
                || lower.startsWith("//a2a");
        return a2aRelated && (path.contains("%") || path.contains(";") || path.startsWith("//"));
    }

    private boolean isReservedA2APath(HttpServletRequest request, String path) {
        if ("/".equals(path) && "POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        if ("/a2a".equals(path) || "/a2a/".equals(path) || "/.well-known/agent-card.json".equals(path)) {
            return true;
        }
        return path.startsWith("/a2a/") || path.startsWith("/.well-known/");
    }
}
