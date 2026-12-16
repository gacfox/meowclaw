package com.gacfox.meowclaw.service.a2a;

import org.a2aproject.sdk.spec.InvalidParamsError;
import org.a2aproject.sdk.spec.TaskState;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

@Component
public class A2ARunRegistry {
    public record ActiveTask(String taskId, String contextId, Long conversationId, String chatRunId) {
        private ActiveTask withChatRunId(String runId) {
            return new ActiveTask(taskId, contextId, conversationId, runId);
        }
    }

    private static final int TERMINAL_HISTORY_LIMIT = 1000;

    private final Map<String, ActiveTask> tasks = new ConcurrentHashMap<>();
    private final Map<Long, String> taskIdsByConversation = new ConcurrentHashMap<>();
    private final Map<String, TaskState> terminalTasks = new ConcurrentHashMap<>();
    private final Queue<String> terminalOrder = new ConcurrentLinkedQueue<>();
    private final Set<String> stopRequestedTasks = ConcurrentHashMap.newKeySet();

    public void register(String taskId, String contextId, Long conversationId) {
        terminalTasks.remove(taskId);
        stopRequestedTasks.remove(taskId);
        String previous = taskIdsByConversation.putIfAbsent(conversationId, taskId);
        if (previous != null) {
            throw new InvalidParamsError("当前 context 已有正在执行的任务，请等待其完成");
        }
        ActiveTask activeTask = new ActiveTask(taskId, contextId, conversationId, null);
        if (tasks.putIfAbsent(taskId, activeTask) != null) {
            taskIdsByConversation.remove(conversationId, taskId);
            throw new InvalidParamsError("taskId 已在执行中");
        }
    }

    public ActiveTask get(String taskId) {
        return tasks.get(taskId);
    }

    public void assignChatRunId(String taskId, String chatRunId) {
        tasks.computeIfPresent(taskId, (id, active) -> active.withChatRunId(chatRunId));
    }

    public void requestStop(String taskId) {
        stopRequestedTasks.add(taskId);
    }

    public boolean consumeStopRequest(String taskId) {
        return stopRequestedTasks.remove(taskId);
    }

    public void markTerminal(String taskId, TaskState state) {
        if (terminalTasks.putIfAbsent(taskId, state) == null) {
            terminalOrder.add(taskId);
            while (terminalTasks.size() > TERMINAL_HISTORY_LIMIT) {
                String oldest = terminalOrder.poll();
                if (oldest != null) {
                    terminalTasks.remove(oldest);
                }
            }
        }
    }

    public TaskState terminalState(String taskId) {
        return terminalTasks.get(taskId);
    }

    public void unregister(String taskId, Long conversationId) {
        tasks.remove(taskId);
        taskIdsByConversation.remove(conversationId, taskId);
        stopRequestedTasks.remove(taskId);
    }
}
