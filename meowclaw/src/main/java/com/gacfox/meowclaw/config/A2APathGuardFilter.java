package com.gacfox.meowclaw.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A2A URL 空间守卫，只负责"哪些路径根本不该被路由"，不负责认证。
 * <p>
 * A2A 的发现与 RPC 端点和前端静态资源共用根命名空间，因此必须挡掉三类请求：
 * <ol>
 *   <li><b>非规范路径</b>：{@code %xx}、{@code ;}、{@code //} 等写法在 Tomcat、Spring 的路径
 *       匹配以及前置反向代理之间可能被解释成不同的 URL，同一个资源出现多种拼写会破坏
 *       agent card 的 URL 身份，也会绕开边缘设备的路径允许列表；</li>
 *   <li><b>保留路径</b>：a2a-spring 自动配置注册了 {@code POST /}、{@code POST /a2a}、
 *       {@code GET /.well-known/agent-card.json} 等单租户端点，本服务使用按智能体区分的
 *       多租户 URL，这些端点必须显式关闭，否则会以未认证方式暴露；</li>
 *   <li><b>SPA 兜底</b>：无斜杠的 {@code /a2a} 会被前端兜底处理器当成路由返回 index.html。</li>
 * </ol>
 * 认证由 {@code AuthInterceptor} 在 handler 映射之后完成，二者职责不重叠。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class A2APathGuardFilter extends OncePerRequestFilter {
    private static final Pattern AGENT_CARD = Pattern.compile("^/\\.well-known/([0-9]+)/agent-card\\.json$");
    private static final Pattern AGENT_RPC = Pattern.compile("^/a2a/agents/([0-9]+)/?$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (isNonCanonicalA2APath(path)) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        boolean agentEndpoint = AGENT_CARD.matcher(path).matches() || AGENT_RPC.matcher(path).matches();
        if (!agentEndpoint && isReservedA2APath(request, path)) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean isNonCanonicalA2APath(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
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
