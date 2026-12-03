package com.gacfox.meowclaw.service.chat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;

/**
 * 单次 Agent 运行的插嘴队列。所有状态变化均以当前实例为锁，取消与取出操作具有明确先后顺序
 */
public class InterjectionQueue {
    private final Queue<PendingInterjection> pending = new ArrayDeque<>();
    private final Map<String, PendingInterjection> interjections = new HashMap<>();
    private boolean closed;

    /**
     * 提交插嘴；运行已关闭时返回null。调用方可在synchronized块内同步广播queued事件后再释放锁
     */
    public synchronized PendingInterjection submit(String content) {
        if (closed) {
            return null;
        }
        PendingInterjection interjection = new PendingInterjection(
                UUID.randomUUID().toString(), content, PendingInterjection.Status.QUEUED);
        pending.add(interjection);
        interjections.put(interjection.getId(), interjection);
        return interjection;
    }

    public synchronized InterjectionCancelResult cancel(String interjectionId) {
        PendingInterjection interjection = interjections.get(interjectionId);
        if (interjection == null) {
            return InterjectionCancelResult.NOT_FOUND;
        }
        if (interjection.getStatus() == PendingInterjection.Status.INJECTED) {
            return InterjectionCancelResult.ALREADY_INJECTED;
        }
        if (interjection.getStatus() == PendingInterjection.Status.CANCELLED) {
            return InterjectionCancelResult.ALREADY_CANCELLED;
        }
        pending.remove(interjection);
        interjection.setStatus(PendingInterjection.Status.CANCELLED);
        return InterjectionCancelResult.CANCELLED;
    }

    /**
     * 取出当前全部待插入消息，保持提交顺序；取出即视为已进入注入阶段，不再允许取消
     */
    public synchronized List<PendingInterjection> drain() {
        List<PendingInterjection> result = new ArrayList<>(pending.size());
        PendingInterjection interjection;
        while ((interjection = pending.poll()) != null) {
            interjection.setStatus(PendingInterjection.Status.INJECTED);
            result.add(interjection);
        }
        return result;
    }

    /**
     * 最终结束时原子地取出消息或关闭队列，避免结束判断与提交之间丢失已受理消息
     */
    public synchronized List<PendingInterjection> drainOrClose() {
        if (pending.isEmpty()) {
            closed = true;
            return List.of();
        }
        return drain();
    }

    /**
     * 关闭运行并取消所有尚未注入的消息
     */
    public synchronized List<PendingInterjection> closeAndCancelAll() {
        closed = true;
        List<PendingInterjection> result = new ArrayList<>(pending.size());
        PendingInterjection interjection;
        while ((interjection = pending.poll()) != null) {
            interjection.setStatus(PendingInterjection.Status.CANCELLED);
            result.add(interjection);
        }
        return result;
    }
}
