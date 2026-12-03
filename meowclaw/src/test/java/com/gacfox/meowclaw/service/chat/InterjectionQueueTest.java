package com.gacfox.meowclaw.service.chat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InterjectionQueueTest {

    @Test
    void drainsAllMessagesInSubmissionOrder() {
        InterjectionQueue queue = new InterjectionQueue();
        PendingInterjection first = queue.submit("第一条");
        PendingInterjection second = queue.submit("第二条");

        List<PendingInterjection> drained = queue.drain();

        assertThat(drained).containsExactly(first, second);
        assertThat(drained).allMatch(item -> item.getStatus() == PendingInterjection.Status.INJECTED);
        assertThat(queue.drain()).isEmpty();
    }

    @Test
    void cancelsOnlyQueuedMessage() {
        InterjectionQueue queue = new InterjectionQueue();
        PendingInterjection cancelled = queue.submit("取消我");
        PendingInterjection injected = queue.submit("保留我");

        assertThat(queue.cancel(cancelled.getId())).isEqualTo(InterjectionCancelResult.CANCELLED);
        assertThat(queue.cancel(cancelled.getId())).isEqualTo(InterjectionCancelResult.ALREADY_CANCELLED);
        assertThat(queue.drain()).containsExactly(injected);
        assertThat(queue.cancel(injected.getId())).isEqualTo(InterjectionCancelResult.ALREADY_INJECTED);
        assertThat(queue.cancel("missing")).isEqualTo(InterjectionCancelResult.NOT_FOUND);
    }

    @Test
    void finalDrainRejectsSubmissionOnlyAfterQueueIsClosedEmpty() {
        InterjectionQueue queue = new InterjectionQueue();
        queue.submit("最后一轮前的插嘴");

        assertThat(queue.drainOrClose()).hasSize(1);
        assertThat(queue.submit("仍然受理")).isNotNull();
        assertThat(queue.drainOrClose()).hasSize(1);
        assertThat(queue.drainOrClose()).isEmpty();
        assertThat(queue.submit("已结束")).isNull();
    }

    @Test
    void closeCancelsOnlyMessagesNotYetInjected() {
        InterjectionQueue queue = new InterjectionQueue();
        PendingInterjection injected = queue.submit("已注入");
        queue.drain();
        PendingInterjection pending = queue.submit("待注入");

        List<PendingInterjection> cancelled = queue.closeAndCancelAll();

        assertThat(cancelled).containsExactly(pending);
        assertThat(injected.getStatus()).isEqualTo(PendingInterjection.Status.INJECTED);
        assertThat(pending.getStatus()).isEqualTo(PendingInterjection.Status.CANCELLED);
        assertThat(queue.submit("已关闭")).isNull();
    }
}
