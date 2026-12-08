package com.gacfox.meowclaw.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class A2APathGuardFilterTest {
    private A2APathGuardFilter filter;

    @BeforeEach
    void setUp() {
        filter = new A2APathGuardFilter();
    }

    @Test
    void canonicalAgentEndpointPassesThrough() throws Exception {
        assertPassed(request("/a2a/agents/42", "POST"));
        assertPassed(request("/a2a/agents/42/", "POST"));
        assertPassed(request("/.well-known/42/agent-card.json", "GET"));
    }

    @Test
    void encodedCardPathIsRejectedBeforeRouting() throws Exception {
        assertRejected(request("/%2Ewell-known/42/agent-card.json", "GET"), 404);
    }

    @Test
    void duplicateLeadingSlashIsRejected() throws Exception {
        assertRejected(request("//a2a/agents/42", "POST"), 404);
    }

    @Test
    void pathParameterSuffixIsRejected() throws Exception {
        assertRejected(request("/a2a/agents/42;x=1", "POST"), 404);
    }

    @Test
    void starterSingleTenantEndpointsAreClosed() throws Exception {
        // a2a-spring 自动配置注册的单租户端点必须不可达。
        assertRejected(request("/a2a", "POST"), 404);
        assertRejected(request("/a2a/", "POST"), 404);
        assertRejected(request("/", "POST"), 404);
        assertRejected(request("/.well-known/agent-card.json", "GET"), 404);
    }

    @Test
    void unrelatedPathsAreNotTouched() throws Exception {
        assertPassed(request("/api/a2a/config", "GET"));
        assertPassed(request("/", "GET"));
        assertPassed(request("/a2a-logo.png", "GET"));
        assertPassed(request("/upload/x.txt", "GET"));
    }

    private void assertPassed(MockHttpServletRequest request) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        assertThat(chain.getRequest()).as("chain should continue for %s", request.getRequestURI()).isNotNull();
    }

    private void assertRejected(MockHttpServletRequest request, int status) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        assertThat(chain.getRequest()).as("chain should stop for %s", request.getRequestURI()).isNull();
        assertThat(response.getStatus()).isEqualTo(status);
    }

    private MockHttpServletRequest request(String path, String method) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI(path);
        request.setMethod(method);
        return request;
    }
}
