package com.gacfox.meowclaw.interceptor.agent;

import com.gacfox.meowclaw.service.chat.InterjectionQueue;
import com.gacfox.proarc.agentic.agent.AgentContext;
import com.gacfox.proarc.agentic.agent.AgentLoopResult;
import com.gacfox.proarc.agentic.agent.interceptor.AgentInterceptorChain;
import com.gacfox.proarc.agentic.model.openai.Message;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UserInterjectionInterceptorTest {

    @Test
    void injectsAllQueuedMessagesBeforeSameLlmCall() {
        InterjectionQueue queue = new InterjectionQueue();
        queue.submit("第一条");
        queue.submit("第二条");
        AgentContext context = context();
        UserInterjectionInterceptor interceptor = interceptor(queue);

        AgentLoopResult result = interceptor.intercept(context, ctx -> {
            assertThat(ctx.getMessages()).extracting(Message::getContent)
                    .containsExactly("第一条", "第二条");
            return AgentLoopResult.continueWith(List.of());
        });

        assertThat(result.isFinished()).isFalse();
        assertThat(context.getMessages()).allMatch(message -> Message.ROLE_USER.equals(message.getRole()));
    }

    @Test
    void continuesFinishedLoopWhenInterjectionArrivesDuringLlmCall() {
        InterjectionQueue queue = new InterjectionQueue();
        AgentContext context = context();
        UserInterjectionInterceptor interceptor = interceptor(queue);
        AgentInterceptorChain finishingChain = ctx -> {
            queue.submit("最终答复期间收到");
            return AgentLoopResult.finishWith(List.of());
        };

        AgentLoopResult result = interceptor.intercept(context, finishingChain);

        assertThat(result.isFinished()).isFalse();
        assertThat(context.getMessages()).extracting(Message::getContent)
                .containsExactly("最终答复期间收到");
    }

    @Test
    void closesQueueWhenLoopFinishesWithoutPendingMessages() {
        InterjectionQueue queue = new InterjectionQueue();
        AgentContext context = context();
        UserInterjectionInterceptor interceptor = interceptor(queue);

        AgentLoopResult result = interceptor.intercept(context,
                ctx -> AgentLoopResult.finishWith(List.of()));

        assertThat(result.isFinished()).isTrue();
        assertThat(queue.submit("太晚了")).isNull();
    }

    @Test
    void cancelledOrStoppedMessagesAreNotInjected() {
        InterjectionQueue queue = new InterjectionQueue();
        var cancelled = queue.submit("已取消");
        queue.cancel(cancelled.getId());
        queue.submit("停止前排队");
        AgentContext context = context();
        context.requestStop();
        UserInterjectionInterceptor interceptor = interceptor(queue);

        interceptor.intercept(context, ctx -> AgentLoopResult.continueWith(List.of()));

        assertThat(context.getMessages()).isEmpty();
        assertThat(queue.closeAndCancelAll()).hasSize(1);
    }

    private static UserInterjectionInterceptor interceptor(InterjectionQueue queue) {
        return new UserInterjectionInterceptor(queue, (context, interjection) ->
                context.getMessages().add(Message.builder()
                        .role(Message.ROLE_USER)
                        .content(interjection.getContent())
                        .build()));
    }

    private static AgentContext context() {
        return AgentContext.builder().messages(new ArrayList<>()).build();
    }
}
