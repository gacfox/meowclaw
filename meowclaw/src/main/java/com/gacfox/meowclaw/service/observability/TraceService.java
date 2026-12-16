package com.gacfox.meowclaw.service.observability;

import com.gacfox.meowclaw.converter.ChatEventConverter;
import com.gacfox.meowclaw.converter.LlmCallLogConverter;
import com.gacfox.meowclaw.dto.common.Pagination;
import com.gacfox.meowclaw.dto.observability.LlmCallLogDTO;
import com.gacfox.meowclaw.dto.observability.TraceDetailDTO;
import com.gacfox.meowclaw.dto.observability.TraceItemDTO;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.entity.ChatEventBatch;
import com.gacfox.meowclaw.entity.Conversation;
import com.gacfox.meowclaw.repository.*;
import com.gacfox.meowclaw.service.chat.ContextCompressionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 追踪观测服务：批次级trace的列表与详情查询
 */
@Service
public class TraceService {
    private final ChatEventBatchRepository batchRepository;
    private final ChatEventRepository chatEventRepository;
    private final LlmCallLogRepository llmCallLogRepository;
    private final ConversationRepository conversationRepository;
    private final AgentRepository agentRepository;
    private final ChatEventConverter chatEventConverter;
    private final LlmCallLogConverter llmCallLogConverter;
    private final ContextCompressionService contextCompressionService;
    private final TraceDeletionRegistry traceDeletionRegistry;

    @Autowired
    public TraceService(ChatEventBatchRepository batchRepository,
                        ChatEventRepository chatEventRepository,
                        LlmCallLogRepository llmCallLogRepository,
                        ConversationRepository conversationRepository,
                        AgentRepository agentRepository,
                        ChatEventConverter chatEventConverter,
                        LlmCallLogConverter llmCallLogConverter,
                        ContextCompressionService contextCompressionService,
                        TraceDeletionRegistry traceDeletionRegistry) {
        this.batchRepository = batchRepository;
        this.chatEventRepository = chatEventRepository;
        this.llmCallLogRepository = llmCallLogRepository;
        this.conversationRepository = conversationRepository;
        this.agentRepository = agentRepository;
        this.chatEventConverter = chatEventConverter;
        this.llmCallLogConverter = llmCallLogConverter;
        this.contextCompressionService = contextCompressionService;
        this.traceDeletionRegistry = traceDeletionRegistry;
    }

    @Transactional(readOnly = true)
    public Pagination<TraceItemDTO> list(Long conversationId, Long agentId, String status, String keyword,
                                         Long startTime, Long endTime, int page, int size) {
        String queryStatus = (status == null || status.isBlank()) ? null : status;
        String queryKeyword = (keyword == null || keyword.isBlank()) ? null : "%" + keyword + "%";
        Page<ChatEventBatch> pageResult = batchRepository.searchTraces(
                conversationId, agentId, queryStatus, queryKeyword, startTime, endTime,
                PageRequest.of(page - 1, size));
        List<ChatEventBatch> batches = pageResult.getContent();

        List<Long> batchIds = batches.stream().map(ChatEventBatch::getId).toList();
        Map<Long, Long> callCounts = new HashMap<>((int) (batchIds.size() / 0.75f) + 1);
        if (!batchIds.isEmpty()) {
            for (Object[] row : llmCallLogRepository.countByBatchIdIn(batchIds)) {
                callCounts.put((Long) row[0], (Long) row[1]);
            }
        }
        Map<Long, Conversation> conversationMap = conversationsOf(batches);
        Map<Long, String> agentNames = agentNamesOf(conversationMap);

        List<TraceItemDTO> list = batches.stream()
                .map(batch -> {
                    Conversation conv = conversationMap.get(batch.getConversationId());
                    return TraceItemDTO.builder()
                            .batchId(batch.getId())
                            .conversationId(batch.getConversationId())
                            .conversationTitle(conv != null ? conv.getTitle() : null)
                            .agentId(conv != null ? conv.getAgentId() : null)
                            .agentName(conv != null ? agentNames.get(conv.getAgentId()) : null)
                            .userContent(batch.getUserContent())
                            .status(batch.getStatus())
                            .inputTokens(batch.getInputTokens())
                            .outputTokens(batch.getOutputTokens())
                            .cachedTokens(batch.getCachedTokens())
                            .llmCallCount(callCounts.getOrDefault(batch.getId(), 0L))
                            .createdAt(batch.getCreatedAt())
                            .completedAt(batch.getCompletedAt())
                            .build();
                }).toList();
        int total = (int) pageResult.getTotalElements();
        int totalPages = (int) Math.ceil((double) total / size);
        return new Pagination<>(list, total, totalPages, page, size);
    }

    @Transactional(readOnly = true)
    public TraceDetailDTO detail(Long batchId) {
        if (!llmCallLogRepository.existsByBatchIdAndPurpose(batchId, "agent")) {
            throw new IllegalArgumentException("追踪不存在");
        }
        ChatEventBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new IllegalArgumentException("批次不存在"));
        Conversation conv = conversationRepository.findById(batch.getConversationId()).orElse(null);
        String agentName = conv != null
                ? agentRepository.findById(conv.getAgentId()).map(Agent::getName).orElse(null) : null;
        return TraceDetailDTO.builder()
                .batchId(batch.getId())
                .conversationId(batch.getConversationId())
                .conversationTitle(conv != null ? conv.getTitle() : null)
                .agentId(conv != null ? conv.getAgentId() : null)
                .agentName(agentName)
                .userContent(batch.getUserContent())
                .attachments(contextCompressionService.parseAttachments(batch.getAttachments()))
                .status(batch.getStatus())
                .errorMessage(batch.getErrorMessage())
                .inputTokens(batch.getInputTokens())
                .outputTokens(batch.getOutputTokens())
                .cachedTokens(batch.getCachedTokens())
                .createdAt(batch.getCreatedAt())
                .completedAt(batch.getCompletedAt())
                .events(chatEventRepository.findByBatchIdOrderByEventOrderAsc(batchId).stream()
                        .map(chatEventConverter::toDTO).toList())
                .llmCalls(llmCallLogRepository.findSummariesByBatchId(batchId))
                .build();
    }

    @Transactional(readOnly = true)
    public LlmCallLogDTO llmCallDetail(Long batchId, Long callId) {
        return llmCallLogRepository.findByIdAndBatchId(callId, batchId)
                .map(llmCallLogConverter::toDTO)
                .orElseThrow(() -> new IllegalArgumentException("LLM 调用记录不存在"));
    }

    @Transactional
    public int delete(Long batchId) {
        return deleteBatch(List.of(batchId));
    }

    @Transactional
    public int deleteBatch(List<Long> batchIds) {
        if (batchIds == null || batchIds.isEmpty()) {
            return 0;
        }
        List<Long> deletableIds = batchRepository.findDeletableTraceIds(
                batchIds.stream().distinct().toList());
        if (deletableIds.isEmpty()) {
            return 0;
        }
        return traceDeletionRegistry.delete(deletableIds, () -> {
            llmCallLogRepository.deleteByBatchIdIn(deletableIds);
            return deletableIds.size();
        });
    }

    @Transactional
    public void deleteAll() {
        List<Long> deletedIds = llmCallLogRepository.findNonRunningBatchIds();
        traceDeletionRegistry.delete(deletedIds, llmCallLogRepository::deleteAllExceptRunning);
    }

    @Transactional
    public int deleteExpired(long cutoff) {
        List<Long> deletedIds = llmCallLogRepository.findExpiredAgentBatchIdsWithoutRecentAgent(cutoff);
        return traceDeletionRegistry.delete(deletedIds,
                () -> llmCallLogRepository.deleteExpiredExceptRunning(cutoff));
    }

    private Map<Long, Conversation> conversationsOf(List<ChatEventBatch> batches) {
        List<Long> conversationIds = batches.stream()
                .map(ChatEventBatch::getConversationId).distinct().toList();
        return conversationRepository.findAllById(conversationIds).stream()
                .collect(Collectors.toMap(Conversation::getId, c -> c));
    }

    private Map<Long, String> agentNamesOf(Map<Long, Conversation> conversationMap) {
        List<Long> agentIds = conversationMap.values().stream()
                .map(Conversation::getAgentId).distinct().toList();
        return agentRepository.findAllById(agentIds).stream()
                .collect(Collectors.toMap(Agent::getId, Agent::getName));
    }
}
