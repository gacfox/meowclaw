package com.gacfox.meowclaw.util;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetryTimeUtilTest {
    @ParameterizedTest
    @CsvSource({
            "0, 0",
            "0.001, 1",
            "0.0004, 0",
            "0.0005, 1",
            "0.0015, 2",
            "1.2344, 1234",
            "1.2345, 1235"
    })
    void roundsSecondsToMillisecondsHalfUp(String seconds, long expected) {
        assertThat(RetryTimeUtil.toMillis(new BigDecimal(seconds))).isEqualTo(expected);
    }

    @Test
    void convertsMillisecondsBackToExactDecimalSeconds() {
        assertThat(RetryTimeUtil.toSeconds(1)).isEqualByComparingTo("0.001");
        assertThat(RetryTimeUtil.toSeconds(1235)).isEqualByComparingTo("1.235");
    }

    @Test
    void rejectsNullNegativeAndOverflow() {
        assertThatThrownBy(() -> RetryTimeUtil.toMillis(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RetryTimeUtil.toMillis(new BigDecimal("-0.0001")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为负数");
        assertThatThrownBy(() -> RetryTimeUtil.toMillis(new BigDecimal("9223372036854776")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("超出支持范围");
    }
}
