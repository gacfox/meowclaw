package com.gacfox.meowclaw.service.chat;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 子智能体运行注册表：维护父会话的直接子任务及其结果交付状态
 */
@Component
public class SubagentRegistry {
    private final Map<Long, List<ChildHandle>> childrenByParent = new ConcurrentHashMap<>();

    public void register(Long parentConversationId, ChildHandle handle) {
        childrenByParent.computeIfAbsent(parentConversationId, k -> new CopyOnWriteArrayList<>()).add(handle);
    }

    public List<ChildHandle> childrenOf(Long parentConversationId) {
        return List.copyOf(childrenByParent.getOrDefault(parentConversationId, List.of()));
    }

    public List<ChildHandle> drainCompleted(Long parentConversationId) {
        List<ChildHandle> completed = childrenOf(parentConversationId).stream()
                .filter(ChildHandle::tryConsume)
                .toList();
        pruneConsumed(parentConversationId);
        return completed;
    }

    public List<ChildHandle> consume(Long parentConversationId, List<ChildHandle> children) {
        List<ChildHandle> consumed = children.stream().filter(ChildHandle::tryConsume).toList();
        pruneConsumed(parentConversationId);
        return consumed;
    }

    public boolean hasPendingAutomaticNotification(Long parentConversationId) {
        return childrenOf(parentConversationId).stream().anyMatch(ChildHandle::needsAutomaticNotification);
    }

    public void suppressNotifications(Long parentConversationId) {
        childrenOf(parentConversationId).forEach(ChildHandle::suppressNotification);
    }

    private void pruneConsumed(Long parentConversationId) {
        childrenByParent.computeIfPresent(parentConversationId, (id, children) -> {
            children.removeIf(child -> child.getResultConsumed().get());
            return children.isEmpty() ? null : children;
        });
    }
}
