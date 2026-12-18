package com.gacfox.meowclaw.dto.memory;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Schema(description = "离线记忆整理运行状态")
public class MemoryConsolidationStatusDTO {
    private RunState state = RunState.IDLE;
    private Long runId;
    private Long startedAt;
    private Long finishedAt;
    private Long currentAgentId;
    private String currentAgentName;
    private int totalAgents;
    private int processedAgents;
    private int sampledCount;
    private int processedCount;
    private int mergedCount;
    private int orphanEntityCount;
    private int llmFailureCount;
    private int staleSkipCount;
    private int indexFailureCount;
    private int failedCount;
    private String error;

    public MemoryConsolidationStatusDTO copy() {
        MemoryConsolidationStatusDTO copy = new MemoryConsolidationStatusDTO();
        copy.state = state;
        copy.runId = runId;
        copy.startedAt = startedAt;
        copy.finishedAt = finishedAt;
        copy.currentAgentId = currentAgentId;
        copy.currentAgentName = currentAgentName;
        copy.totalAgents = totalAgents;
        copy.processedAgents = processedAgents;
        copy.sampledCount = sampledCount;
        copy.processedCount = processedCount;
        copy.mergedCount = mergedCount;
        copy.orphanEntityCount = orphanEntityCount;
        copy.llmFailureCount = llmFailureCount;
        copy.staleSkipCount = staleSkipCount;
        copy.indexFailureCount = indexFailureCount;
        copy.failedCount = failedCount;
        copy.error = error;
        return copy;
    }

    public enum RunState {
        IDLE,
        RUNNING,
        COMPLETED,
        FAILED
    }
}
