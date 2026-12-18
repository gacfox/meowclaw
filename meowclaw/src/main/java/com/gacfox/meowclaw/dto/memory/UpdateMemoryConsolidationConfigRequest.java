package com.gacfox.meowclaw.dto.memory;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Schema(description = "更新离线记忆整理配置")
public class UpdateMemoryConsolidationConfigRequest {
    @NotNull(message = "enabled 不能为空")
    private Boolean enabled;

    @NotNull(message = "triggerType 不能为空")
    private MemoryConsolidationTriggerType triggerType;

    private String cronExpression;
    private Integer intervalMinutes;
}
