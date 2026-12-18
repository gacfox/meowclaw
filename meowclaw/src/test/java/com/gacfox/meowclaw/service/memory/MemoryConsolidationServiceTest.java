package com.gacfox.meowclaw.service.memory;

import com.gacfox.meowclaw.dto.memory.MemoryConsolidationDecision;
import com.gacfox.meowclaw.dto.memory.MemoryConsolidationStatusDTO;
import com.gacfox.meowclaw.dto.memory.MemoryNodeDTO;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.repository.AgentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MemoryConsolidationServiceTest {
    private AgentRepository agentRepository;
    private MemoryService memoryService;
    private MemoryExtractionService extractionService;
    private ThreadPoolTaskExecutor executor;
    private MemoryConsolidationService service;

    @BeforeEach
    void setUp() {
        agentRepository = mock(AgentRepository.class);
        memoryService = mock(MemoryService.class);
        extractionService = mock(MemoryExtractionService.class);
        executor = mock(ThreadPoolTaskExecutor.class);
        doAnswer(invocation -> {
            invocation.getArgument(0, Runnable.class).run();
            return null;
        }).when(executor).execute(any(Runnable.class));
        service = new MemoryConsolidationService(agentRepository, memoryService, extractionService, executor);

        Agent agent = new Agent();
        agent.setId(7L);
        agent.setName("研发助手");
        when(agentRepository.findAll(any(Sort.class))).thenReturn(List.of(agent));
    }

    @Test
    void mergesIntoAnchorAndSkipsMergedSourceLaterInSameRun() {
        MemoryNodeDTO anchor = memory(1L, "目标");
        MemoryNodeDTO source = memory(2L, "来源");
        when(memoryService.sampleForConsolidation(7L, 20)).thenReturn(List.of(anchor, source));
        when(memoryService.findConsolidationCandidates(eq(7L), eq(anchor), eq(20), anySet()))
                .thenReturn(List.of(source));
        when(extractionService.decideConsolidation(7L, anchor, List.of(source)))
                .thenReturn(decision(source.getId(), "合并后的完整内容"));
        when(memoryService.mergeConsolidation(7L, anchor, source, "合并后的完整内容"))
                .thenReturn(MemoryConsolidationMergeResult.MERGED);
        when(memoryService.cleanupOrphanEntities(7L)).thenReturn(2);

        assertThat(service.trigger()).isTrue();

        MemoryConsolidationStatusDTO status = service.getStatus();
        assertThat(status.getState()).isEqualTo(MemoryConsolidationStatusDTO.RunState.COMPLETED);
        assertThat(status.getSampledCount()).isEqualTo(2);
        assertThat(status.getProcessedCount()).isEqualTo(2);
        assertThat(status.getMergedCount()).isEqualTo(1);
        assertThat(status.getOrphanEntityCount()).isEqualTo(2);
        assertThat(status.getFailedCount()).isZero();
        verify(extractionService, times(1)).decideConsolidation(anyLong(), any(), anyList());
        verify(memoryService, times(1)).findConsolidationCandidates(anyLong(), any(), anyInt(), anySet());
    }

    @Test
    void llmFailureKeepsMemoryAndStillCleansOrphans() {
        MemoryNodeDTO anchor = memory(1L, "目标");
        MemoryNodeDTO source = memory(2L, "来源");
        when(memoryService.sampleForConsolidation(7L, 20)).thenReturn(List.of(anchor));
        when(memoryService.findConsolidationCandidates(eq(7L), eq(anchor), eq(20), anySet()))
                .thenReturn(List.of(source));
        when(extractionService.decideConsolidation(7L, anchor, List.of(source)))
                .thenThrow(new IllegalStateException("模型不可用"));
        when(memoryService.cleanupOrphanEntities(7L)).thenReturn(1);

        service.trigger();

        MemoryConsolidationStatusDTO status = service.getStatus();
        assertThat(status.getState()).isEqualTo(MemoryConsolidationStatusDTO.RunState.COMPLETED);
        assertThat(status.getLlmFailureCount()).isEqualTo(1);
        assertThat(status.getMergedCount()).isZero();
        assertThat(status.getOrphanEntityCount()).isEqualTo(1);
        verify(memoryService, never()).mergeConsolidation(anyLong(), any(), any(), anyString());
    }

    @Test
    void invalidCandidateIdIsIgnored() {
        MemoryNodeDTO anchor = memory(1L, "目标");
        MemoryNodeDTO source = memory(2L, "来源");
        when(memoryService.sampleForConsolidation(7L, 20)).thenReturn(List.of(anchor));
        when(memoryService.findConsolidationCandidates(eq(7L), eq(anchor), eq(20), anySet()))
                .thenReturn(List.of(source));
        when(extractionService.decideConsolidation(7L, anchor, List.of(source)))
                .thenReturn(decision(999L, "不能执行"));

        service.trigger();

        assertThat(service.getStatus().getMergedCount()).isZero();
        verify(memoryService, never()).mergeConsolidation(anyLong(), any(), any(), anyString());
    }

    @Test
    void runningTaskRejectsDuplicateTrigger() {
        doNothing().when(executor).execute(any(Runnable.class));
        assertThat(service.trigger()).isTrue();
        assertThat(service.trigger()).isFalse();
        assertThat(service.getStatus().getState()).isEqualTo(MemoryConsolidationStatusDTO.RunState.RUNNING);
    }

    private MemoryNodeDTO memory(Long id, String content) {
        MemoryNodeDTO dto = new MemoryNodeDTO();
        dto.setId(id);
        dto.setType("fact");
        dto.setContent(content);
        dto.setCreatedAt(100L);
        dto.setUpdatedAt(100L);
        return dto;
    }

    private MemoryConsolidationDecision decision(Long sourceId, String content) {
        return new MemoryConsolidationDecision(
                MemoryConsolidationDecision.Action.MERGE, sourceId, content);
    }
}
