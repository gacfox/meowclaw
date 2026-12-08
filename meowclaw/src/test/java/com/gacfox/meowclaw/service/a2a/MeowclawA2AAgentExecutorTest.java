package com.gacfox.meowclaw.service.a2a;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gacfox.meowclaw.dto.chat.ChatEventDTO;
import com.gacfox.meowclaw.service.chat.ChatService;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.auth.AuthenticatedUser;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.ContentTypeNotSupportedError;
import org.a2aproject.sdk.spec.DataPart;
import org.a2aproject.sdk.spec.MessageSendParams;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TaskStatus;
import org.a2aproject.sdk.spec.TextPart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MeowclawA2AAgentExecutorTest {
    private ChatService chatService;
    private A2AConversationService conversationService;
    private A2ARunRegistry runRegistry;
    private MeowclawA2AAgentExecutor executor;
    private AgentEmitter emitter;

    @BeforeEach
    void setUp() {
        chatService = mock(ChatService.class);
        conversationService = mock(A2AConversationService.class);
        runRegistry = new A2ARunRegistry();
        org.a2aproject.sdk.server.tasks.TaskStore taskStore = mock(org.a2aproject.sdk.server.tasks.TaskStore.class);
        when(taskStore.get(anyString())).thenAnswer(invocation -> Task.builder()
                .id(invocation.getArgument(0)).contextId("ctx")
                .status(new TaskStatus(TaskState.TASK_STATE_COMPLETED))
                .build());
        executor = new MeowclawA2AAgentExecutor(chatService, conversationService, runRegistry, new ObjectMapper(), taskStore);
        emitter = mock(AgentEmitter.class);
        when(conversationService.getOrCreateConversation(1L, "ctx")).thenReturn(10L);
    }

    @Test
    void streamsDeltasWithoutDuplicatingCompletedContent() {
        when(chatService.chatWithRunId(eq(10L), eq("hello"), eq(List.of()))).thenReturn(new ChatService.ChatRun("run", Flux.just(
                event("content_delta", "你"),
                event("content_delta", "好"),
                event("completed", "你好"))));

        executor.execute(request("task", "ctx", "hello"), emitter);

        verify(emitter).submit();
        verify(emitter).addArtifact(anyList(), eq("response-task"), eq("response"), isNull(), eq(false), eq(false));
        verify(emitter).addArtifact(anyList(), eq("response-task"), eq("response"), isNull(), eq(true), eq(true));
        verify(emitter).complete();
        verify(emitter, never()).fail(any(Message.class));
    }

    @Test
    void pendingApprovalMapsToAuthRequired() {
        when(chatService.chatWithRunId(eq(10L), eq("hello"), eq(List.of()))).thenReturn(new ChatService.ChatRun("run", Flux.just(
                event("approval", "{\"decision\":\"pending\"}"),
                event("approval", "{\"decision\":\"approved\"}"),
                event("completed", "done"))));

        executor.execute(request("task", "ctx", "hello"), emitter);

        verify(emitter).requiresAuth(any(Message.class));
        verify(emitter).complete();
    }

    @Test
    void suspendedExecutionFailsInsteadOfCompleting() {
        when(chatService.chatWithRunId(eq(10L), eq("hello"), eq(List.of())))
                .thenReturn(new ChatService.ChatRun("run", Flux.just(event("suspended", "paused"))));

        executor.execute(request("task", "ctx", "hello"), emitter);

        verify(emitter).fail(any(Message.class));
        verify(emitter, never()).complete();
    }

    @Test
    void acceptsTextPlainWithCharsetParameter() {
        Message message = Message.builder().role(Message.Role.ROLE_USER)
                .parts(List.of(new TextPart("hello", null, "text/plain; charset=utf-8")))
                .contextId("ctx")
                .build();
        RequestContext context = new RequestContext.Builder()
                .setParams(MessageSendParams.builder().message(message).build())
                .setTaskId("task").setContextId("ctx")
                .setServerCallContext(callContext())
                .build();
        when(chatService.chatWithRunId(eq(10L), eq("hello"), eq(List.of())))
                .thenReturn(new ChatService.ChatRun("run", Flux.just(event("completed", "done"))));

        executor.execute(context, emitter);

        verify(emitter).complete();
    }

    @Test
    void rejectsNonTextPartsBeforeStartingAgent() {
        Message message = Message.builder().role(Message.Role.ROLE_USER)
                .parts(List.of(new DataPart(Map.of("key", "value"))))
                .contextId("ctx")
                .build();
        RequestContext context = new RequestContext.Builder()
                .setParams(MessageSendParams.builder().message(message).build())
                .setTaskId("task").setContextId("ctx")
                .setServerCallContext(callContext())
                .build();

        assertThatThrownBy(() -> executor.execute(context, emitter))
                .isInstanceOf(ContentTypeNotSupportedError.class);
        verify(chatService, never()).chatWithRunId(anyLong(), anyString(), anyList());
    }

    @Test
    void repeatedCancelIsAcceptedWhenTaskAlreadyStopped() {
        runRegistry.register("task", "ctx", 10L);
        runRegistry.markTerminal("task", TaskState.TASK_STATE_CANCELED);
        runRegistry.unregister("task", 10L);
        when(conversationService.getExistingConversation(1L, "ctx")).thenReturn(10L);
        RequestContext context = request("task", "ctx", "hello");

        executor.cancel(context, emitter);

        verify(chatService, never()).stop(anyLong());
        verify(emitter, never()).cancel();
    }

    @Test
    void cancelDuringStartupIsQueuedUntilChatRunExists() {
        runRegistry.register("task", "ctx", 10L);
        when(conversationService.getExistingConversation(1L, "ctx")).thenReturn(10L);

        executor.cancel(request("task", "ctx", "hello"), emitter);

        assertThat(runRegistry.consumeStopRequest("task")).isTrue();
        verify(emitter).cancel();
        verify(chatService, never()).stop(anyLong());
    }

    @Test
    void startupCancellationIsAppliedWithoutCompletingTask() {
        RequestContext context = request("task", "ctx", "hello");
        when(conversationService.getExistingConversation(1L, "ctx")).thenReturn(10L);
        when(chatService.stop(10L, "run")).thenReturn(true);
        when(chatService.chatWithRunId(eq(10L), eq("hello"), eq(List.of()))).thenAnswer(invocation -> {
            executor.cancel(context, emitter);
            return new ChatService.ChatRun("run", Flux.empty());
        });

        executor.execute(context, emitter);

        verify(chatService).stop(10L, "run");
        verify(emitter).cancel();
        verify(emitter, never()).complete();
    }

    @Test
    void cancelStopsRegisteredConversationWithoutEmittingDuplicateTerminalEvent() {
        runRegistry.register("task", "ctx", 10L);
        runRegistry.assignChatRunId("task", "run");
        when(conversationService.getExistingConversation(1L, "ctx")).thenReturn(10L);
        when(chatService.stop(10L, "run")).thenReturn(true);
        RequestContext context = request("task", "ctx", "hello");
        Task task = Task.builder()
                .id("task").contextId("ctx")
                .status(new TaskStatus(TaskState.TASK_STATE_WORKING))
                .build();
        context = new RequestContext.Builder()
                .setParams(MessageSendParams.builder().message(userMessage("hello")).build())
                .setTaskId("task").setContextId("ctx").setTask(task)
                .setServerCallContext(callContext())
                .build();

        executor.cancel(context, emitter);

        verify(chatService).stop(10L, "run");
        verify(emitter).cancel();
    }

    private RequestContext request(String taskId, String contextId, String text) {
        return new RequestContext.Builder()
                .setParams(MessageSendParams.builder().message(userMessage(text)).build())
                .setTaskId(taskId)
                .setContextId(contextId)
                .setServerCallContext(callContext())
                .build();
    }

    private ServerCallContext callContext() {
        return new ServerCallContext(new AuthenticatedUser(A2AConstants.API_KEY_USERNAME),
                Map.of(A2AConstants.AGENT_ID_ATTRIBUTE, 1L), Set.of());
    }

    private Message userMessage(String text) {
        return Message.builder().role(Message.Role.ROLE_USER)
                .parts(List.of(new TextPart(text))).build();
    }

    private ChatEventDTO event(String type, String content) {
        return ChatEventDTO.builder().type(type).content(content).build();
    }
}
