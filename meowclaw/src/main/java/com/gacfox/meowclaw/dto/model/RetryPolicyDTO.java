package com.gacfox.meowclaw.dto.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.gacfox.meowclaw.entity.RetryStrategy;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "大语言模型请求重试策略")
public class RetryPolicyDTO {
    @Schema(description = "重试策略：NONE 不重试，FIXED 固定间隔，EXPONENTIAL 指数退避")
    private RetryStrategy strategy;

    @Min(value = 0, message = "最大重试次数不能为负数")
    @Schema(description = "最大额外重试次数，不包含首次请求，0 表示不重试")
    private Integer maxRetries;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    @DecimalMin(value = "0", message = "固定重试间隔不能为负数")
    @Schema(description = "固定重试间隔（秒），保存时四舍五入到毫秒")
    private BigDecimal fixedDelaySeconds;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    @DecimalMin(value = "0", message = "指数退避上限不能为负数")
    @Schema(description = "指数退避上限（秒），保存时四舍五入到毫秒")
    private BigDecimal maxBackoffSeconds;
}
