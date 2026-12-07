package com.gacfox.meowclaw.service.chat;

import lombok.Getter;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 子任务句柄。
 */
@Getter
public class ChildHandle {
    /**
     * 子会话ID
     */
    private final Long childConversationId;
    /**
     * 父批次中subagent事件ID
     */
    private final Long eventId;
    /**
     * 子任务描述
     */
    private final String description;
    /**
     * 子任务输出，运行结束时完成（失败/停止以文本完成，不抛异常）
     */
    private final CompletableFuture<String> future;
    private final AtomicBoolean resultConsumed = new AtomicBoolean();
    private final AtomicBoolean notificationSuppressed = new AtomicBoolean();

    public ChildHandle(Long childConversationId, Long eventId, String description, CompletableFuture<String> future) {
        this.childConversationId = childConversationId;
        this.eventId = eventId;
        this.description = description;
        this.future = future;
    }

    public boolean tryConsume() {
        return future.isDone() && resultConsumed.compareAndSet(false, true);
    }

    public boolean needsAutomaticNotification() {
        return future.isDone() && !resultConsumed.get() && !notificationSuppressed.get();
    }

    public void suppressNotification() {
        notificationSuppressed.set(true);
    }
}
