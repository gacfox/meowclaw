package com.gacfox.meowclaw.converter;

import com.gacfox.meowclaw.dto.model.LlmDTO;
import com.gacfox.meowclaw.entity.Llm;
import com.gacfox.meowclaw.entity.RetryStrategy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LlmConverterTest {
    private final LlmConverter converter = new LlmConverterImpl();

    @Test
    void mapsRetryPolicyBetweenEntityAndDto() {
        Llm entity = new Llm();
        entity.setRetryStrategy(RetryStrategy.FIXED);
        entity.setMaxRetries(3);
        entity.setFixedDelayMs(1L);

        LlmDTO dto = converter.toDTO(entity);
        Llm mapped = converter.toEntity(dto);

        assertThat(dto.getRetryPolicy().getStrategy()).isEqualTo(RetryStrategy.FIXED);
        assertThat(dto.getRetryPolicy().getMaxRetries()).isEqualTo(3);
        assertThat(dto.getRetryPolicy().getFixedDelaySeconds()).isEqualByComparingTo("0.001");
        assertThat(mapped.getRetryStrategy()).isEqualTo(RetryStrategy.FIXED);
        assertThat(mapped.getMaxRetries()).isEqualTo(3);
        assertThat(mapped.getFixedDelayMs()).isEqualTo(1L);
    }
}
