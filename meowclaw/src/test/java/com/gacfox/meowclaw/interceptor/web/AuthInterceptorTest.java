package com.gacfox.meowclaw.interceptor.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gacfox.meowclaw.dto.user.UserDTO;
import com.gacfox.meowclaw.service.a2a.A2AConfigService;
import com.gacfox.meowclaw.service.a2a.A2AConstants;
import com.gacfox.meowclaw.util.JsonUtil;
import com.gacfox.meowclaw.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthInterceptorTest {
    private static final String JWT_SECRET = "MeowClawTestSecretKeyForJwtTokenSigningMustBeLongEnough";

    private A2AConfigService a2aConfigService;
    private JwtUtil jwtUtil;
    private AuthInterceptor interceptor;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        a2aConfigService = mock(A2AConfigService.class);
        jwtUtil = new JwtUtil(JWT_SECRET, 1, objectMapper);
        interceptor = new AuthInterceptor(new JsonUtil(objectMapper), jwtUtil, a2aConfigService);
    }

    // ---------- A2A 通道 ----------

    @Test
    void enabledAgentEndpointRequiresValidKey() throws Exception {
        when(a2aConfigService.isEnabled()).thenReturn(true);
        when(a2aConfigService.matchesApiKey(anyString())).thenReturn(false);
        MockHttpServletRequest request = request("/a2a/agents/42", "POST");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean passed = interceptor.preHandle(request, response, new Object());

        assertThat(passed).isFalse();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("unauthorized");
        assertThat(request.getAttribute(A2AConstants.AUTHENTICATED_ATTRIBUTE)).isNull();
    }

    @Test
    void validKeyMarksRequestAuthenticated() throws Exception {
        when(a2aConfigService.isEnabled()).thenReturn(true);
        when(a2aConfigService.matchesApiKey("secret")).thenReturn(true);
        MockHttpServletRequest request = request("/a2a/agents/42", "POST");
        request.addHeader(A2AConstants.API_KEY_HEADER, "secret");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean passed = interceptor.preHandle(request, response, new Object());

        assertThat(passed).isTrue();
        assertThat(request.getAttribute(A2AConstants.AUTHENTICATED_ATTRIBUTE)).isEqualTo(Boolean.TRUE);
    }

    @Test
    void agentCardEndpointUsesApiKeyNotJwt() throws Exception {
        when(a2aConfigService.isEnabled()).thenReturn(true);
        when(a2aConfigService.matchesApiKey("secret")).thenReturn(true);
        MockHttpServletRequest request = request("/.well-known/42/agent-card.json", "GET");
        request.addHeader(A2AConstants.API_KEY_HEADER, "secret");
        request.addHeader("Authorization", "Bearer not-a-real-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean passed = interceptor.preHandle(request, response, new Object());

        assertThat(passed).isTrue();
        assertThat(request.getAttribute("currentUser")).isNull();
    }

    @Test
    void disabledServiceHidesAgentEndpoint() throws Exception {
        when(a2aConfigService.isEnabled()).thenReturn(false);
        MockHttpServletRequest request = request("/.well-known/42/agent-card.json", "GET");
        request.addHeader(A2AConstants.API_KEY_HEADER, "secret");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean passed = interceptor.preHandle(request, response, new Object());

        assertThat(passed).isFalse();
        assertThat(response.getStatus()).isEqualTo(404);
    }

    @Test
    void alreadyAuthenticatedAsyncDispatchIsNotReverified() throws Exception {
        MockHttpServletRequest request = request("/a2a/agents/42", "POST");
        request.setAttribute(A2AConstants.AUTHENTICATED_ATTRIBUTE, Boolean.TRUE);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean passed = interceptor.preHandle(request, response, new Object());

        assertThat(passed).isTrue();
    }

    // ---------- JWT 通道 ----------

    @Test
    void apiRequestWithValidTokenResolvesUser() throws Exception {
        UserDTO user = new UserDTO();
        user.setId(7L);
        user.setUsername("alice");
        MockHttpServletRequest request = request("/api/agents", "GET");
        request.addHeader("Authorization", "Bearer " + jwtUtil.generateToken(user));
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean passed = interceptor.preHandle(request, response, new Object());

        assertThat(passed).isTrue();
        assertThat(((UserDTO) request.getAttribute("currentUser")).getUsername()).isEqualTo("alice");
    }

    @Test
    void apiRequestWithoutTokenIsRejected() throws Exception {
        MockHttpServletRequest request = request("/api/agents", "GET");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean passed = interceptor.preHandle(request, response, new Object());

        assertThat(passed).isFalse();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("未登录");
    }

    @Test
    void apiA2AConfigStillUsesJwt() throws Exception {
        // /api/a2a 是管理面配置接口，不能被 API Key 分支截走。
        when(a2aConfigService.isEnabled()).thenReturn(true);
        MockHttpServletRequest request = request("/api/a2a/config", "GET");
        request.addHeader(A2AConstants.API_KEY_HEADER, "secret");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean passed = interceptor.preHandle(request, response, new Object());

        assertThat(passed).isFalse();
        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void invalidTokenIsRejected() throws Exception {
        MockHttpServletRequest request = request("/api/agents", "GET");
        request.addHeader("Authorization", "Bearer broken");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean passed = interceptor.preHandle(request, response, new Object());

        assertThat(passed).isFalse();
        assertThat(response.getStatus()).isEqualTo(401);
    }

    private MockHttpServletRequest request(String path, String method) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI(path);
        request.setMethod(method);
        return request;
    }
}
