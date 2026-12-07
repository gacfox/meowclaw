package com.gacfox.meowclaw.dto.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "语言模型连接测试结果")
public class LlmTestResultDTO {
    @Schema(description = "是否测试成功")
    private boolean success;
    @Schema(description = "模型响应正文预览")
    private String content;
    @Schema(description = "请求耗时（毫秒）")
    private Long durationMs;
    @Schema(description = "错误信息")
    private String errorMessage;
}
