package com.gacfox.meowclaw.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gacfox.meowclaw.service.a2a.A2AConfigService;
import com.gacfox.meowclaw.service.a2a.A2AConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class A2AAuthenticationFilterTest {
    private A2AConfigService configService;
    private A2AAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        configService = mock(A2AConfigService.class);
        filter = new A2AAuthenticationFilter(configService, new ObjectMapper());
    }

    @Test
    void canonicalAgentEndpointRequiresValidKey() throws Exception {
        when(configService.isEnabled()).thenReturn(true);
        when(configService.matchesApiKey(anyString())).thenReturn(false);
        MockHttpServletRequest request = request("/a2a/agents/42", "POST");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void encodedCardPathIsRejectedBeforeRouting() throws Exception {
        MockHttpServletRequest request = request("/%2Ewell-known/42/agent-card.json", "GET");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void duplicateLeadingSlashIsRejected() throws Exception {
        MockHttpServletRequest request = request("//a2a/agents/42", "POST");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void validKeySetsAuthenticatedAttribute() throws Exception {
        when(configService.isEnabled()).thenReturn(true);
        when(configService.matchesApiKey("secret")).thenReturn(true);
        MockHttpServletRequest request = request("/a2a/agents/42", "POST");
        request.addHeader(A2AConstants.API_KEY_HEADER, "secret");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(request.getAttribute(A2AConstants.AUTHENTICATED_ATTRIBUTE)).isEqualTo(Boolean.TRUE);
    }

    @Test
    void disabledServiceReturnsNotFound() throws Exception {
        when(configService.isEnabled()).thenReturn(false);
        MockHttpServletRequest request = request("/.well-known/42/agent-card.json", "GET");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(chain.getRequest()).isNull();
    }

    private MockHttpServletRequest request(String path, String method) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI(path);
        request.setMethod(method);
        return request;
    }
}
