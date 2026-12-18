package com.gacfox.meowclaw.service.memory;

import com.gacfox.meowclaw.dto.memory.MemoryConsolidationDecision;
import com.gacfox.meowclaw.dto.memory.MemoryConsolidationStatusDTO;
import com.gacfox.meowclaw.dto.memory.MemoryNodeDTO;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.repository.AgentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

@Slf4j
@Service
public class MemoryConsolidationService {
    static final int SAMPLE_SIZE = 20;
    static final int CANDIDATE_LIMIT = 20;

    private final AgentRepository agentRepository;
    private final MemoryService memoryService;
    private final MemoryExtractionService memoryExtractionService;
    private final ThreadPoolTaskExecutor executor;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicLong runSequence = new AtomicLong();
    private final Object statusMonitor = new Object();
    private MemoryConsolidationStatusDTO status = new MemoryConsolidationStatusDTO();

    @Autowired
    public MemoryConsolidationService(AgentRepository agentRepository,
                                      MemoryService memoryService,
                                      MemoryExtractionService memoryExtractionService,
                                      @Qualifier("memoryConsolidationExecutor") ThreadPoolTaskExecutor executor) {
        this.agentRepository = agentRepository;
        this.memoryService = memoryService;
        this.memoryExtractionService = memoryExtractionService;
        this.executor = executor;
    }

    public MemoryConsolidationStatusDTO getStatus() {
        synchronized (statusMonitor) {
            return status.copy();
        }
    }

    /**
     * 异步提交一轮整理。自动与手动入口共用防重入锁，已有任务运行时返回 false。
     */
    public boolean trigger() {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        long runId = runSequence.incrementAndGet();
        beginRun(runId);
        try {
            executor.execute(() -> executeRun(runId));
            return true;
        } catch (RuntimeException e) {
            running.set(false);
            updateStatus(current -> {
                current.setState(MemoryConsolidationStatusDTO.RunState.FAILED);
                current.setFinishedAt(System.currentTimeMillis());
                current.setError("整理任务提交失败: " + e.getMessage());
            });
            throw e;
        }
    }

    private void executeRun(long runId) {
        try {
            List<Agent> agents = agentRepository.findAll(Sort.by("id"));
            updateStatus(current -> current.setTotalAgents(agents.size()));
            for (Agent agent : agents) {
                updateStatus(current -> {
                    current.setCurrentAgentId(agent.getId());
                    current.setCurrentAgentName(agent.getName());
                });
                try {
                    consolidateAgent(agent.getId());
                } catch (Exception e) {
                    updateStatus(current -> current.setFailedCount(current.getFailedCount() + 1));
                    log.error("离线记忆整理失败，跳过智能体: agentId={}", agent.getId(), e);
                } finally {
                    updateStatus(current -> current.setProcessedAgents(current.getProcessedAgents() + 1));
                }
            }
            updateStatus(current -> {
                current.setState(MemoryConsolidationStatusDTO.RunState.COMPLETED);
                current.setFinishedAt(System.currentTimeMillis());
                current.setCurrentAgentId(null);
                current.setCurrentAgentName(null);
            });
            MemoryConsolidationStatusDTO result = getStatus();
            log.info("离线记忆整理完成: runId={}, sampled={}, merged={}, orphans={}, llmFailures={}, staleSkips={}, indexFailures={}, failures={}",
                    runId, result.getSampledCount(), result.getMergedCount(), result.getOrphanEntityCount(),
                    result.getLlmFailureCount(), result.getStaleSkipCount(), result.getIndexFailureCount(),
                    result.getFailedCount());
        } catch (Exception e) {
            updateStatus(current -> {
                current.setState(MemoryConsolidationStatusDTO.RunState.FAILED);
                current.setFinishedAt(System.currentTimeMillis());
                current.setError(e.getMessage());
                current.setCurrentAgentId(null);
                current.setCurrentAgentName(null);
            });
            log.error("离线记忆整理任务失败: runId={}", runId, e);
        } finally {
            running.set(false);
        }
    }

    private void consolidateAgent(Long agentId) {
        List<MemoryNodeDTO> anchors = memoryService.sampleForConsolidation(agentId, SAMPLE_SIZE);
        updateStatus(current -> current.setSampledCount(current.getSampledCount() + anchors.size()));
        Set<Long> mergedSourceIds = new HashSet<>();
        for (MemoryNodeDTO anchor : anchors) {
            try {
                if (mergedSourceIds.contains(anchor.getId())) {
                    continue;
                }
                Set<Long> excludedIds = new HashSet<>(mergedSourceIds);
                excludedIds.add(anchor.getId());
                List<MemoryNodeDTO> candidates = memoryService.findConsolidationCandidates(
                        agentId, anchor, CANDIDATE_LIMIT, excludedIds);
                if (candidates.isEmpty()) {
                    continue;
                }

                MemoryConsolidationDecision decision;
                try {
                    decision = memoryExtractionService.decideConsolidation(agentId, anchor, candidates);
                } catch (Exception e) {
                    updateStatus(current -> current.setLlmFailureCount(current.getLlmFailureCount() + 1));
                    log.warn("离线记忆合并决策失败，保持原记忆: agentId={}, memoryId={}, error={}",
                            agentId, anchor.getId(), e.getMessage());
                    continue;
                }
                if (!isValidMerge(decision, candidates)) {
                    continue;
                }
                MemoryNodeDTO source = candidates.stream()
                        .filter(candidate -> candidate.getId().equals(decision.getSourceMemoryId()))
                        .findFirst()
                        .orElseThrow();
                if (!anchor.getType().equals(source.getType())) {
                    continue;
                }
                MemoryConsolidationMergeResult mergeResult = memoryService.mergeConsolidation(
                        agentId, anchor, source, decision.getMergedContent().trim());
                switch (mergeResult) {
                    case MERGED -> {
                        mergedSourceIds.add(source.getId());
                        updateStatus(current -> current.setMergedCount(current.getMergedCount() + 1));
                    }
                    case INDEX_FAILED -> {
                        mergedSourceIds.add(source.getId());
                        updateStatus(current -> {
                            current.setMergedCount(current.getMergedCount() + 1);
                            current.setIndexFailureCount(current.getIndexFailureCount() + 1);
                            current.setFailedCount(current.getFailedCount() + 1);
                        });
                    }
                    case STALE -> updateStatus(current -> current.setStaleSkipCount(current.getStaleSkipCount() + 1));
                    default -> throw new IllegalStateException("不支持的离线记忆合并结果");
                }
            } catch (Exception e) {
                updateStatus(current -> current.setFailedCount(current.getFailedCount() + 1));
                log.warn("离线整理单条记忆失败: agentId={}, memoryId={}", agentId, anchor.getId(), e);
            } finally {
                updateStatus(current -> current.setProcessedCount(current.getProcessedCount() + 1));
            }
        }
        try {
            int deleted = memoryService.cleanupOrphanEntities(agentId);
            updateStatus(current -> current.setOrphanEntityCount(current.getOrphanEntityCount() + deleted));
        } catch (Exception e) {
            updateStatus(current -> current.setFailedCount(current.getFailedCount() + 1));
            log.warn("孤立记忆实体清理失败: agentId={}", agentId, e);
        }
    }

    private boolean isValidMerge(MemoryConsolidationDecision decision, List<MemoryNodeDTO> candidates) {
        if (decision == null || decision.getAction() != MemoryConsolidationDecision.Action.MERGE
                || decision.getSourceMemoryId() == null
                || decision.getMergedContent() == null || decision.getMergedContent().isBlank()) {
            return false;
        }
        return candidates.stream().anyMatch(candidate -> candidate.getId().equals(decision.getSourceMemoryId()));
    }

    private void beginRun(long runId) {
        synchronized (statusMonitor) {
            status = new MemoryConsolidationStatusDTO();
            status.setState(MemoryConsolidationStatusDTO.RunState.RUNNING);
            status.setRunId(runId);
            status.setStartedAt(System.currentTimeMillis());
        }
    }

    private void updateStatus(Consumer<MemoryConsolidationStatusDTO> updater) {
        synchronized (statusMonitor) {
            updater.accept(status);
        }
    }
}
