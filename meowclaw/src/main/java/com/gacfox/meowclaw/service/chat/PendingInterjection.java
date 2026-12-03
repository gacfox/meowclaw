package com.gacfox.meowclaw.service.chat;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

/**
 * 当前运行中等待注入的用户插嘴，仅在内存中维护排队状态
 */
@Getter
@AllArgsConstructor(access = AccessLevel.PACKAGE)
public class PendingInterjection {
    private final String id;
    private final String content;
    @Setter(AccessLevel.PACKAGE)
    private volatile Status status;

    public enum Status {
        QUEUED,
        INJECTED,
        CANCELLED
    }
}
