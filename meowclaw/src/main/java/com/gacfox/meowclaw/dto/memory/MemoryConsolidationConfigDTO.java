package com.gacfox.meowclaw.dto.memory;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
@Schema(description = "离线记忆整理配置")
public class MemoryConsolidationConfigDTO {
    private boolean enabled;
    private MemoryConsolidationTriggerType triggerType;
    private String cronExpression;
    private int intervalMinutes;
}
