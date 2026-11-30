package com.gacfox.meowclaw.entity;

/**
 * 大语言模型请求重试策略。
 */
public enum RetryStrategy {
    NONE,
    FIXED,
    EXPONENTIAL
}
