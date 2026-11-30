package com.gacfox.meowclaw.service.model;

import com.gacfox.meowclaw.dto.model.RetryPolicyDTO;
import com.gacfox.meowclaw.entity.Llm;
import com.gacfox.meowclaw.entity.RetryStrategy;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmServiceRetryPolicyTest {
    private final LlmService llmService = new LlmService(null, null, null, null);

    @Test
    void defaultsToNoRetry() {
        Llm llm = new Llm();

        llmService.applyRetryPolicy(llm, null);

        assertThat(llm.getRetryStrategy()).isEqualTo(RetryStrategy.NONE);
        assertThat(llm.getMaxRetries()).isZero();
        assertThat(llm.getFixedDelayMs()).isNull();
        assertThat(llm.getMaxBackoffMs()).isNull();
    }

    @Test
    void appliesFixedPolicyAndClearsExponentialSettings() {
        Llm llm = new Llm();
        llm.setMaxBackoffMs(30000L);

        llmService.applyRetryPolicy(llm, new RetryPolicyDTO(
                RetryStrategy.FIXED, 3, new BigDecimal("0.0015"), new BigDecimal("30")));

        assertThat(llm.getRetryStrategy()).isEqualTo(RetryStrategy.FIXED);
        assertThat(llm.getMaxRetries()).isEqualTo(3);
        assertThat(llm.getFixedDelayMs()).isEqualTo(2L);
        assertThat(llm.getMaxBackoffMs()).isNull();
    }

    @Test
    void appliesExponentialPolicyAndClearsFixedSettings() {
        Llm llm = new Llm();
        llm.setFixedDelayMs(1000L);

        llmService.applyRetryPolicy(llm, new RetryPolicyDTO(
                RetryStrategy.EXPONENTIAL, 0, new BigDecimal("1"), new BigDecimal("0.0005")));

        assertThat(llm.getRetryStrategy()).isEqualTo(RetryStrategy.EXPONENTIAL);
        assertThat(llm.getMaxRetries()).isZero();
        assertThat(llm.getFixedDelayMs()).isNull();
        assertThat(llm.getMaxBackoffMs()).isEqualTo(1L);
    }

    @Test
    void validatesStrategySpecificFields() {
        assertThatThrownBy(() -> llmService.applyRetryPolicy(new Llm(), new RetryPolicyDTO(
                RetryStrategy.FIXED, null, BigDecimal.ONE, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("最大重试次数");
        assertThatThrownBy(() -> llmService.applyRetryPolicy(new Llm(), new RetryPolicyDTO(
                RetryStrategy.FIXED, 1, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("固定重试间隔");
        assertThatThrownBy(() -> llmService.applyRetryPolicy(new Llm(), new RetryPolicyDTO(
                RetryStrategy.EXPONENTIAL, 1, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("指数退避上限");
    }
}
