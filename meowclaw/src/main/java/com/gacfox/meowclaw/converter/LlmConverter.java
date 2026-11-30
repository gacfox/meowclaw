package com.gacfox.meowclaw.converter;

import com.gacfox.meowclaw.dto.model.LlmDTO;
import com.gacfox.meowclaw.dto.model.RetryPolicyDTO;
import com.gacfox.meowclaw.entity.Llm;
import com.gacfox.meowclaw.util.RetryTimeUtil;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

import java.math.BigDecimal;

@Mapper(componentModel = "spring")
public interface LlmConverter {
    @Mapping(target = "retryPolicy", source = ".")
    LlmDTO toDTO(Llm entity);

    @Mapping(target = "retryStrategy", source = "retryPolicy.strategy")
    @Mapping(target = "maxRetries", source = "retryPolicy.maxRetries")
    @Mapping(target = "fixedDelayMs", source = "retryPolicy.fixedDelaySeconds", qualifiedByName = "secondsToMillis")
    @Mapping(target = "maxBackoffMs", source = "retryPolicy.maxBackoffSeconds", qualifiedByName = "secondsToMillis")
    Llm toEntity(LlmDTO dto);

    @Mapping(target = "strategy", source = "retryStrategy")
    @Mapping(target = "fixedDelaySeconds", source = "fixedDelayMs", qualifiedByName = "millisToSeconds")
    @Mapping(target = "maxBackoffSeconds", source = "maxBackoffMs", qualifiedByName = "millisToSeconds")
    RetryPolicyDTO toRetryPolicy(Llm entity);

    @Named("secondsToMillis")
    static Long secondsToMillis(BigDecimal seconds) {
        return seconds == null ? null : RetryTimeUtil.toMillis(seconds);
    }

    @Named("millisToSeconds")
    static BigDecimal millisToSeconds(Long millis) {
        return millis == null ? null : RetryTimeUtil.toSeconds(millis);
    }
}
