package com.gacfox.meowclaw.service.a2a;

import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.TaskAuthorizationProvider;
import org.a2aproject.sdk.server.auth.TaskOperation;
import org.a2aproject.sdk.server.auth.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class A2ATaskAuthorizationProvider implements TaskAuthorizationProvider {
    private static final Logger log = LoggerFactory.getLogger(A2ATaskAuthorizationProvider.class);

    @Override
    public boolean checkRead(ServerCallContext context, String taskId, TaskOperation operation) {
        return allowed(context);
    }

    @Override
    public boolean checkWrite(ServerCallContext context, String taskId, TaskOperation operation) {
        return allowed(context);
    }

    @Override
    public boolean checkCreate(ServerCallContext context, TaskOperation operation) {
        return allowed(context);
    }

    @Override
    public boolean isTaskRecorded(String taskId) {
        return false;
    }

    @Override
    public void recordOwnership(ServerCallContext context, String taskId, TaskOperation operation) {
        // 单一全局 Key 对所有任务生效，无需额外 ownership 存储。
    }

    private boolean allowed(ServerCallContext context) {
        if (context == null) {
            return false;
        }
        User user = context.getUser();
        // 认证已在 AuthInterceptor 完成，这里只回答"当前调用者是否可信"。
        // 单一全局 API Key 不对应具体用户，因此不存在任务归属隔离。
        boolean allowed = user != null && user.isAuthenticated();
        if (!allowed) {
            log.debug("A2A task authorization denied: user={}, authenticated={}",
                    user == null ? null : user.getUsername(), user != null && user.isAuthenticated());
        }
        return allowed;
    }
}
