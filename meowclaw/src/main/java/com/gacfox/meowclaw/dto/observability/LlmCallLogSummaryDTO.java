package com.gacfox.meowclaw.dto.observability;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "语言模型调用摘要，完整报文通过单条详情接口按需查询")
public class LlmCallLogSummaryDTO {
    @Schema(description = "调用日志 ID")
    private Long id;
    @Schema(description = "调用用途")
    private String purpose;
    @Schema(description = "模型名称")
    private String model;
    @Schema(description = "调用状态")
    private String status;
    @Schema(description = "输入 Token 数")
    private Long inputTokens;
    @Schema(description = "输出 Token 数")
    private Long outputTokens;
    @Schema(description = "总 Token 数")
    private Long totalTokens;
    @Schema(description = "缓存输入 Token 数，未上报时为 null")
    private Long cachedTokens;
    @Schema(description = "调用耗时（毫秒）")
    private Long durationMs;
    @Schema(description = "调用时间戳")
    private Long createdAt;
}
