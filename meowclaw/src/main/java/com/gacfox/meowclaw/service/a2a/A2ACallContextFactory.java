package com.gacfox.meowclaw.service.a2a;

import io.a2aspring.web.ServerCallContextFactory;
import jakarta.servlet.http.HttpServletRequest;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.AuthenticatedUser;
import org.a2aproject.sdk.server.auth.UnauthenticatedUser;
import org.a2aproject.sdk.server.auth.User;
import org.a2aproject.sdk.spec.TransportProtocol;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Component
public class A2ACallContextFactory implements ServerCallContextFactory {
    @Override
    public ServerCallContext create(HttpServletRequest request) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put(ServerCallContext.TRANSPORT_KEY, TransportProtocol.JSONRPC);
        state.put("headers", safeHeaders(request));
        Object agentId = request.getAttribute(A2AConstants.AGENT_ID_ATTRIBUTE);
        if (agentId instanceof Long id) {
            state.put(A2AConstants.AGENT_ID_ATTRIBUTE, id);
        }
        User user = Boolean.TRUE.equals(request.getAttribute(A2AConstants.AUTHENTICATED_ATTRIBUTE))
                ? new AuthenticatedUser(A2AConstants.API_KEY_USERNAME)
                : UnauthenticatedUser.INSTANCE;
        return new ServerCallContext(user, state, Set.of(), request.getHeader("A2A-Version"));
    }

    private Map<String, String> safeHeaders(HttpServletRequest request) {
        Enumeration<String> names = request.getHeaderNames();
        if (names == null) return Map.of();
        Map<String, String> headers = new LinkedHashMap<>();
        Collections.list(names).forEach(name -> {
            if (!A2AConstants.API_KEY_HEADER.equalsIgnoreCase(name)
                    && !"Authorization".equalsIgnoreCase(name)) {
                headers.put(name, request.getHeader(name));
            }
        });
        return Map.copyOf(headers);
    }
}
