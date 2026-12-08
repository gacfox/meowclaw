package com.gacfox.meowclaw.interceptor.web;

import com.gacfox.meowclaw.dto.common.ApiResult;
import com.gacfox.meowclaw.dto.user.UserDTO;
import com.gacfox.meowclaw.service.a2a.A2AConfigService;
import com.gacfox.meowclaw.service.a2a.A2AConstants;
import com.gacfox.meowclaw.util.JsonUtil;
import com.gacfox.meowclaw.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一认证拦截器。
 * <p>
 * 本服务对外只有两种凭证体系，二者互斥地作用于不同的 URL 空间：
 * <ul>
 *   <li>{@code /api/**}：浏览器会话使用的 JWT，身份解析为 {@link UserDTO}；</li>
 *   <li>{@code /a2a/**} 与 {@code /.well-known/**}：A2A 客户端使用的全局 API Key，
 *       身份解析为 {@link A2AConstants#API_KEY_USERNAME} 服务账号。</li>
 * </ul>
 * 认证通过后只做一件事：把身份写进请求属性，供 {@code AuthUtil} 与
 * {@code A2ACallContextFactory} 消费。授权判定不在这里。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {
    private static final String AUTH_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String USER_ATTR = "currentUser";

    private final JsonUtil jsonUtil;
    private final JwtUtil jwtUtil;
    private final A2AConfigService a2aConfigService;

    @Autowired
    public AuthInterceptor(JsonUtil jsonUtil, JwtUtil jwtUtil, A2AConfigService a2aConfigService) {
        this.jsonUtil = jsonUtil;
        this.jwtUtil = jwtUtil;
        this.a2aConfigService = a2aConfigService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String path = pathWithinApplication(request);
        return isA2APath(path) ? a2aApiKey(request, response) : jwt(request, response);
    }

    /**
     * A2A 通道：服务未开启时对客户端伪装成端点不存在，避免暴露部署细节。
     */
    private boolean a2aApiKey(HttpServletRequest request, HttpServletResponse response) throws Exception {
        // SSE 流式响应会触发 ASYNC 二次派发，此处已认证过，无需重新校验。
        if (Boolean.TRUE.equals(request.getAttribute(A2AConstants.AUTHENTICATED_ATTRIBUTE))) {
            return true;
        }
        if (!a2aConfigService.isEnabled()) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return false;
        }
        if (!a2aConfigService.matchesApiKey(request.getHeader(A2AConstants.API_KEY_HEADER))) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", "unauthorized");
            body.put("message", "缺少或无效的 " + A2AConstants.API_KEY_HEADER);
            response.getWriter().write(jsonUtil.dump(body));
            return false;
        }
        request.setAttribute(A2AConstants.AUTHENTICATED_ATTRIBUTE, Boolean.TRUE);
        return true;
    }

    private boolean jwt(HttpServletRequest request, HttpServletResponse response) throws Exception {
        String authHeader = request.getHeader(AUTH_HEADER);
        if (authHeader != null && authHeader.startsWith(BEARER_PREFIX)) {
            try {
                String token = authHeader.substring(BEARER_PREFIX.length());
                UserDTO user = jwtUtil.parseToken(token);
                request.setAttribute(USER_ATTR, user);
                return true;
            } catch (Exception ignored) {
            }
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(jsonUtil.dump(ApiResult.failure("未登录")));
        return false;
    }

    private boolean isA2APath(String path) {
        return path.equals("/a2a") || path.startsWith("/a2a/")
                || path.equals("/.well-known") || path.startsWith("/.well-known/");
    }

    private String pathWithinApplication(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return "";
        }
        String contextPath = request.getContextPath();
        return contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)
                ? uri.substring(contextPath.length())
                : uri;
    }
}
