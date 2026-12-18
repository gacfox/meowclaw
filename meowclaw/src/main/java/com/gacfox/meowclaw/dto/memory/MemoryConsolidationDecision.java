package com.gacfox.meowclaw.dto.memory;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "离线记忆整理决策")
public class MemoryConsolidationDecision {
    private Action action;
    private Long sourceMemoryId;
    private String mergedContent;

    public enum Action {
        KEEP_BOTH,
        MERGE
    }
}
