package com.gacfox.meowclaw.interceptor.agent;

import com.gacfox.meowclaw.service.chat.ChildHandle;
import com.gacfox.meowclaw.service.chat.SubagentRegistry;
import com.gacfox.meowclaw.service.chat.SubagentResultFormatter;
import com.gacfox.proarc.agentic.agent.AgentContext;
import com.gacfox.proarc.agentic.agent.AgentLoopResult;
import com.gacfox.proarc.agentic.agent.interceptor.AgentInterceptor;
import com.gacfox.proarc.agentic.agent.interceptor.AgentInterceptorChain;
import com.gacfox.proarc.agentic.model.openai.Message;

import java.util.List;

/**
 * 子智能体结果通知拦截器：在LLM调用边界交付已完成且尚未消费的结果，不阻塞父运行
 */
public class SubagentResultInterceptor implements AgentInterceptor {
    private final SubagentRegistry subagentRegistry;
    private final SubagentResultFormatter resultFormatter;

    public SubagentResultInterceptor(SubagentRegistry subagentRegistry, SubagentResultFormatter resultFormatter) {
        this.subagentRegistry = subagentRegistry;
        this.resultFormatter = resultFormatter;
    }

    @Override
    public AgentLoopResult intercept(AgentContext context, AgentInterceptorChain chain) {
        if (!context.isStopRequested()) {
            injectCompleted(context);
        }
        AgentLoopResult result = chain.next(context);
        if (!result.isFinished() || result.isSuspended() || context.isStopRequested()) {
            return result;
        }
        if (!injectCompleted(context)) {
            return result;
        }
        return AgentLoopResult.continueWith(result.getResponses());
    }

    private boolean injectCompleted(AgentContext context) {
        Object conversationId = context.getVariables().get("conversationId");
        if (!(conversationId instanceof Number)) {
            return false;
        }
        List<ChildHandle> completed = subagentRegistry.drainCompleted(((Number) conversationId).longValue());
        if (completed.isEmpty()) {
            return false;
        }
        context.getMessages().add(Message.builder()
                .role(Message.ROLE_USER).content(resultFormatter.format(completed)).build());
        return true;
    }
}
