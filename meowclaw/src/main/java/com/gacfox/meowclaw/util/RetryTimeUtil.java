package com.gacfox.meowclaw.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 重试时间的秒与毫秒转换。
 */
public final class RetryTimeUtil {
    private static final BigDecimal MILLIS_PER_SECOND = BigDecimal.valueOf(1000);

    private RetryTimeUtil() {
    }

    public static long toMillis(BigDecimal seconds) {
        if (seconds == null) {
            throw new IllegalArgumentException("重试时间不能为空");
        }
        if (seconds.signum() < 0) {
            throw new IllegalArgumentException("重试时间不能为负数");
        }
        try {
            return seconds.multiply(MILLIS_PER_SECOND)
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("重试时间超出支持范围", e);
        }
    }

    public static BigDecimal toSeconds(long millis) {
        return BigDecimal.valueOf(millis).movePointLeft(3);
    }
}
