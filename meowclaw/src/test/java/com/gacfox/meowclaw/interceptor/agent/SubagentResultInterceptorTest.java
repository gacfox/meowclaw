package com.gacfox.meowclaw.interceptor.agent;

import com.gacfox.meowclaw.service.chat.ChildHandle;
import com.gacfox.meowclaw.service.chat.SubagentRegistry;
import com.gacfox.meowclaw.service.chat.SubagentResultFormatter;
import com.gacfox.proarc.agentic.agent.AgentContext;
import com.gacfox.proarc.agentic.agent.AgentLoopResult;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class SubagentResultInterceptorTest {

    private SubagentResultInterceptor interceptor(SubagentRegistry registry) {
        return new SubagentResultInterceptor(registry,
                new SubagentResultFormatter(new ClassPathResource("prompt/subagent-result-prompt.md")));
    }

    private static AgentContext contextWithConversation(long conversationId) {
        return AgentContext.builder()
                .messages(new ArrayList<>())
                .variables(new ConcurrentHashMap<>(Map.of("conversationId", conversationId)))
                .build();
    }

    @Test
    void proceedsDirectlyWhenNoChildren() {
        SubagentResultInterceptor interceptor = interceptor(new SubagentRegistry());
        AgentContext context = contextWithConversation(1L);
        AtomicBoolean proceeded = new AtomicBoolean();

        interceptor.intercept(context, c -> {
            proceeded.set(true);
            return AgentLoopResult.continueWith(List.of());
        });

        assertThat(proceeded).isTrue();
        assertThat(context.getMessages()).isEmpty();
    }

    @Test
    void doesNotWaitForPendingChild() {
        SubagentRegistry registry = new SubagentRegistry();
        registry.register(1L, new ChildHandle(11L, 100L, "任务", new CompletableFuture<>()));
        SubagentResultInterceptor interceptor = interceptor(registry);
        AgentContext context = contextWithConversation(1L);
        AtomicBoolean proceeded = new AtomicBoolean();

        AgentLoopResult result = interceptor.intercept(context, c -> {
            proceeded.set(true);
            return AgentLoopResult.finishWith(List.of());
        });

        assertThat(proceeded).isTrue();
        assertThat(result.isFinished()).isTrue();
        assertThat(context.getMessages()).isEmpty();
        assertThat(registry.childrenOf(1L)).hasSize(1);
    }

    @Test
    void injectsCompletedResultBeforeNextLlmCall() {
        SubagentRegistry registry = new SubagentRegistry();
        registry.register(1L, new ChildHandle(11L, 100L, "任务一", CompletableFuture.completedFuture("结果A")));
        registry.register(1L, new ChildHandle(12L, 101L, "任务二", CompletableFuture.completedFuture("结果B")));
        SubagentResultInterceptor interceptor = interceptor(registry);
        AgentContext context = contextWithConversation(1L);

        interceptor.intercept(context, c -> AgentLoopResult.continueWith(List.of()));

        assertThat(registry.childrenOf(1L)).isEmpty();
        assertThat(context.getMessages()).hasSize(1);
        String content = (String) context.getMessages().get(0).getContent();
        assertThat(content).contains("任务一", "结果A", "任务二", "结果B");
    }

    @Test
    void continuesWhenResultArrivesWhileFinishing() {
        SubagentRegistry registry = new SubagentRegistry();
        CompletableFuture<String> future = new CompletableFuture<>();
        registry.register(1L, new ChildHandle(11L, 100L, "任务", future));
        SubagentResultInterceptor interceptor = interceptor(registry);
        AgentContext context = contextWithConversation(1L);

        AgentLoopResult result = interceptor.intercept(context, c -> {
            future.complete("完成");
            return AgentLoopResult.finishWith(List.of());
        });

        assertThat(result.isFinished()).isFalse();
        assertThat(context.getMessages()).hasSize(1);
        assertThat((String) context.getMessages().get(0).getContent()).contains("完成");
    }

    @Test
    void doesNotDeliverResultsAfterStopRequested() {
        SubagentRegistry registry = new SubagentRegistry();
        registry.register(1L, new ChildHandle(11L, 100L, "任务", CompletableFuture.completedFuture("结果")));
        SubagentResultInterceptor interceptor = interceptor(registry);
        AgentContext context = contextWithConversation(1L);
        context.requestStop();

        AgentLoopResult result = interceptor.intercept(context, c -> AgentLoopResult.finishWith(List.of()));

        assertThat(result.isFinished()).isTrue();
        assertThat(context.getMessages()).isEmpty();
        assertThat(registry.childrenOf(1L)).hasSize(1);
    }
}
