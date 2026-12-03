package com.gacfox.meowclaw.interceptor.agent;

import com.gacfox.meowclaw.service.chat.InterjectionQueue;
import com.gacfox.meowclaw.service.chat.PendingInterjection;
import com.gacfox.proarc.agentic.agent.AgentContext;
import com.gacfox.proarc.agentic.agent.AgentLoopResult;
import com.gacfox.proarc.agentic.agent.interceptor.AgentInterceptor;
import com.gacfox.proarc.agentic.agent.interceptor.AgentInterceptorChain;

import java.util.List;

/**
 * 在下一次LLM调用前注入用户插嘴；模型准备结束时若仍有排队消息，则继续一轮以响应最新消息
 */
public class UserInterjectionInterceptor implements AgentInterceptor {
    private final InterjectionQueue queue;
    private final InterjectionAppender appender;

    public UserInterjectionInterceptor(InterjectionQueue queue, InterjectionAppender appender) {
        this.queue = queue;
        this.appender = appender;
    }

    @Override
    public AgentLoopResult intercept(AgentContext context, AgentInterceptorChain chain) {
        if (!context.isStopRequested()) {
            appendAll(context, queue.drain());
        }
        AgentLoopResult result = chain.next(context);
        if (!result.isFinished() || result.isSuspended() || context.isStopRequested()) {
            return result;
        }
        List<PendingInterjection> finalBatch = queue.drainOrClose();
        if (finalBatch.isEmpty()) {
            return result;
        }
        appendAll(context, finalBatch);
        return AgentLoopResult.continueWith(result.getResponses());
    }

    private void appendAll(AgentContext context, List<PendingInterjection> interjections) {
        for (PendingInterjection interjection : interjections) {
            appender.append(context, interjection);
        }
    }

    @Override
    public int getOrder() {
        return -45;
    }

    @FunctionalInterface
    public interface InterjectionAppender {
        void append(AgentContext context, PendingInterjection interjection);
    }
}
