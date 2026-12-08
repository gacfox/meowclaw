package com.gacfox.meowclaw.service.a2a;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gacfox.meowclaw.dto.chat.ChatEventDTO;
import com.gacfox.meowclaw.service.chat.ChatService;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.server.tasks.TaskStore;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.ContentTypeNotSupportedError;
import org.a2aproject.sdk.spec.InvalidParamsError;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.TaskNotCancelableError;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TextPart;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

@Component
public class MeowclawA2AAgentExecutor implements AgentExecutor {
    private static final Logger log = LoggerFactory.getLogger(MeowclawA2AAgentExecutor.class);

    private final ChatService chatService;
    private final A2AConversationService conversationService;
    private final A2ARunRegistry runRegistry;
    private final ObjectMapper objectMapper;
    private final TaskStore taskStore;

    @Autowired
    public MeowclawA2AAgentExecutor(ChatService chatService,
                                    A2AConversationService conversationService,
                                    A2ARunRegistry runRegistry,
                                    ObjectMapper objectMapper,
                                    TaskStore taskStore) {
        this.chatService = chatService;
        this.conversationService = conversationService;
        this.runRegistry = runRegistry;
        this.objectMapper = objectMapper;
        this.taskStore = taskStore;
    }

    @Override
    public void execute(RequestContext context, AgentEmitter emitter) throws A2AError {
        Long agentId = agentId(context);
        validateTextMessage(context.getMessage());
        String userInput = context.getUserInput("\n");
        if (userInput.isBlank()) {
            throw new InvalidParamsError("消息文本不能为空");
        }
        long conversationId = conversationService.getOrCreateConversation(agentId, context.getContextId());
        runRegistry.register(context.getTaskId(), context.getContextId(), conversationId);
        ResponseArtifacts artifacts = new ResponseArtifacts(context.getTaskId(), emitter);
        boolean terminal = false;
        try {
            if (context.getTask() == null) {
                emitter.submit();
            }
            emitter.startWork();
            ChatService.ChatRun chatRun = chatService.chatWithRunId(conversationId, userInput, List.of());
            runRegistry.assignChatRunId(context.getTaskId(), chatRun.runId());
            if (runRegistry.consumeStopRequest(context.getTaskId())) {
                chatService.stop(conversationId, chatRun.runId());
            }
            for (ChatEventDTO event : chatRun.events().toIterable()) {
                if (terminal) continue;
                terminal = handleEvent(event, emitter, artifacts, context.getTaskId());
            }
            if (!terminal && runRegistry.terminalState(context.getTaskId()) == TaskState.TASK_STATE_CANCELED) {
                terminal = true;
            }
            if (!terminal) {
                artifacts.flush();
                runRegistry.markTerminal(context.getTaskId(), TaskState.TASK_STATE_COMPLETED);
                emitter.complete();
            }
            awaitTerminalPersisted(context.getTaskId());
        } catch (Exception e) {
            log.warn("A2A 任务执行失败: taskId={}, conversationId={}", context.getTaskId(), conversationId, e);
            if (!terminal) {
                artifacts.flush();
                runRegistry.markTerminal(context.getTaskId(), TaskState.TASK_STATE_FAILED);
                emitter.fail(agentMessage("智能体执行失败，请在 Meowclaw 追踪记录中查看原因"));
                awaitTerminalPersisted(context.getTaskId());
            }
        } finally {
            runRegistry.unregister(context.getTaskId(), conversationId);
        }
    }

    @Override
    public void cancel(RequestContext context, AgentEmitter emitter) throws A2AError {
        if (context.getTask() != null && context.getTask().status().state().isFinal()) {
            throw new TaskNotCancelableError("终态任务不能取消");
        }
        Long agentId = agentId(context);
        long conversationId = conversationService.getExistingConversation(agentId, context.getContextId());
        A2ARunRegistry.ActiveTask activeTask = runRegistry.get(context.getTaskId());
        if (activeTask == null) {
            if (runRegistry.terminalState(context.getTaskId()) == TaskState.TASK_STATE_CANCELED) {
                return;
            }
            throw new TaskNotCancelableError("任务未在执行中，无法取消");
        }
        if (!activeTask.conversationId().equals(conversationId)) {
            throw new TaskNotCancelableError("任务未在执行中，无法取消");
        }
        boolean accepted;
        if (activeTask.chatRunId() == null) {
            runRegistry.requestStop(context.getTaskId());
            accepted = true;
        } else {
            accepted = chatService.stop(conversationId, activeTask.chatRunId());
        }
        if (!accepted) {
            throw new TaskNotCancelableError("任务未在执行中，无法取消");
        }
        runRegistry.markTerminal(context.getTaskId(), TaskState.TASK_STATE_CANCELED);
        emitter.cancel();
        // 执行线程收到 stopped 后仅清理，不重复发射 CANCELED。
    }

    private boolean handleEvent(ChatEventDTO event, AgentEmitter emitter, ResponseArtifacts artifacts, String taskId) {
        String type = event.getType();
        if (type == null) return false;
        return switch (type) {
            case "content_delta" -> {
                artifacts.append(event.getContent());
                yield false;
            }
            case "content" -> {
                artifacts.fallback(event.getContent());
                yield false;
            }
            case "completed" -> {
                artifacts.complete(event.getContent());
                runRegistry.markTerminal(taskId, TaskState.TASK_STATE_COMPLETED);
                emitter.complete();
                yield true;
            }
            case "stopped" -> {
                artifacts.flush();
                if (runRegistry.terminalState(taskId) != TaskState.TASK_STATE_CANCELED) {
                    runRegistry.markTerminal(taskId, TaskState.TASK_STATE_CANCELED);
                    emitter.cancel();
                }
                yield true;
            }
            case "error", "suspended" -> {
                artifacts.flush();
                runRegistry.markTerminal(taskId, TaskState.TASK_STATE_FAILED);
                emitter.fail(agentMessage("智能体执行中断，请在 Meowclaw 追踪记录中查看原因"));
                yield true;
            }
            case "approval" -> {
                handleApproval(event, emitter);
                yield false;
            }
            case "tool_call" -> {
                if (event.getToolName() != null && !event.getToolName().isBlank()) {
                    emitter.startWork(agentMessage("正在调用工具：" + event.getToolName()));
                }
                yield false;
            }
            default -> false;
        };
    }

    private void handleApproval(ChatEventDTO event, AgentEmitter emitter) {
        String decision = null;
        try {
            JsonNode root = objectMapper.readTree(event.getContent());
            decision = root.path("decision").asText(null);
        } catch (Exception ignored) {
        }
        if (decision == null || "pending".equals(decision)) {
            emitter.requiresAuth(agentMessage("工具调用需要人工审批，请在 Meowclaw 会话中处理；任务将在审批后继续。"));
        } else {
            emitter.startWork();
        }
    }

    private void awaitTerminalPersisted(String taskId) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            var task = taskStore.get(taskId);
            if (task != null && task.status().state().isFinal()) {
                return;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
        log.warn("A2A 任务终态持久化等待超时: taskId={}", taskId);
    }

    private Long agentId(RequestContext context) {
        if (context.getCallContext() == null) {
            throw new InvalidParamsError("缺少智能体路由信息");
        }
        Object value = context.getCallContext().getState().get(A2AConstants.AGENT_ID_ATTRIBUTE);
        if (value instanceof Long id) return id;
        if (value instanceof Number number) return number.longValue();
        throw new InvalidParamsError("缺少智能体路由信息");
    }

    private void validateTextMessage(Message message) {
        if (message == null || message.parts() == null || message.parts().isEmpty()) {
            throw new InvalidParamsError("消息不能为空");
        }
        for (Part<?> part : message.parts()) {
            if (!(part instanceof TextPart)) {
                throw new ContentTypeNotSupportedError(null, "当前仅支持文本 TextPart", null);
            }
            if (part instanceof TextPart textPart && !supportedTextMediaType(textPart.mediaType())) {
                throw new ContentTypeNotSupportedError(null, "当前仅支持 text/plain", null);
            }
        }
    }

    private boolean supportedTextMediaType(String mediaType) {
        if (mediaType == null || "text".equalsIgnoreCase(mediaType)) return true;
        try {
            org.springframework.http.MediaType parsed = org.springframework.http.MediaType.parseMediaType(mediaType);
            return "text".equalsIgnoreCase(parsed.getType())
                    && ("plain".equalsIgnoreCase(parsed.getSubtype())
                    || "text".equalsIgnoreCase(mediaType));
        } catch (Exception e) {
            return false;
        }
    }

    private Message agentMessage(String text) {
        return Message.builder()
                .role(Message.Role.ROLE_AGENT)
                .parts(List.of(new TextPart(text)))
                .build();
    }

    private static final class ResponseArtifacts {
        private final String artifactId;
        private final AgentEmitter emitter;
        private String pendingDelta;
        private String fallbackContent;
        private boolean started;

        private ResponseArtifacts(String taskId, AgentEmitter emitter) {
            this.artifactId = "response-" + taskId;
            this.emitter = emitter;
        }

        private void append(String delta) {
            if (delta == null || delta.isEmpty()) return;
            if (pendingDelta != null) {
                emit(pendingDelta, false);
            }
            pendingDelta = delta;
        }

        private void fallback(String content) {
            if (content != null && !content.isBlank()) {
                fallbackContent = content;
            }
        }

        private void complete(String completedContent) {
            if (pendingDelta != null) {
                emit(pendingDelta, true);
                pendingDelta = null;
            } else {
                String content = completedContent == null || completedContent.isBlank()
                        ? fallbackContent : completedContent;
                if (content != null && !content.isBlank() && !started) {
                    emit(content, true);
                }
            }
        }

        private void flush() {
            if (pendingDelta != null) {
                emit(pendingDelta, true);
                pendingDelta = null;
            } else if (!started && fallbackContent != null && !fallbackContent.isBlank()) {
                emit(fallbackContent, true);
            }
        }

        private void emit(String content, boolean lastChunk) {
            emitter.addArtifact(List.of(new TextPart(content)), artifactId, "response", null,
                    started, lastChunk);
            started = true;
        }
    }
}
