package com.gacfox.meowclaw.service.memory;

import com.gacfox.meowclaw.dto.memory.MemoryConsolidationDecision;
import com.gacfox.meowclaw.dto.memory.MemoryNodeDTO;
import com.gacfox.meowclaw.dto.memory.MemoryWriteDecision;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.entity.Llm;
import com.gacfox.meowclaw.entity.MemoryEntity;
import com.gacfox.meowclaw.interceptor.llm.*;
import com.gacfox.meowclaw.repository.AgentRepository;
import com.gacfox.meowclaw.repository.LlmRepository;
import com.gacfox.meowclaw.repository.MemoryEntityRepository;
import com.gacfox.meowclaw.service.model.EmbeddingService;
import com.gacfox.meowclaw.service.observability.LlmCallLogService;
import com.gacfox.meowclaw.service.observability.TokenUsageService;
import com.gacfox.meowclaw.util.CapabilityUtil;
import com.gacfox.meowclaw.util.JsonUtil;
import com.gacfox.proarc.agentic.client.LlmClient;
import com.gacfox.proarc.agentic.client.OpenAiLlmClient;
import com.gacfox.proarc.agentic.model.openai.Message;
import com.gacfox.proarc.agentic.model.openai.ModelInfo;
import com.gacfox.proarc.agentic.prompt.PromptTemplate;
import com.gacfox.proarc.agentic.structured.StructuredChatRequest;
import com.gacfox.proarc.agentic.structured.StructuredExecutor;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import reactor.netty.http.client.HttpClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 调用辅助LLM对记忆写入做决策并抽取记忆结构
 */
@Slf4j
@Service
public class MemoryExtractionService {
    private static final int MAX_REFERENCE_ENTITIES = 200;

    private final AgentRepository agentRepository;
    private final LlmRepository llmRepository;
    private final MemoryEntityRepository memoryEntityRepository;
    private final MemoryLuceneSearcher luceneSearcher;
    private final EmbeddingService embeddingService;
    private final HttpClient httpClient;
    private final LlmLoggingInterceptor llmLoggingInterceptor;
    private final LlmCallLogService llmCallLogService;
    private final TokenUsageService tokenUsageService;
    private final JsonUtil jsonUtil;

    @Value("classpath:prompt/memory-write-prompt.md")
    private Resource promptResource;

    @Value("classpath:prompt/memory-consolidation-prompt.md")
    private Resource consolidationPromptResource;

    private String promptTemplate;
    private String consolidationPromptTemplate;

    @Autowired
    public MemoryExtractionService(AgentRepository agentRepository,
                                   LlmRepository llmRepository,
                                   MemoryEntityRepository memoryEntityRepository,
                                   MemoryLuceneSearcher luceneSearcher,
                                   EmbeddingService embeddingService,
                                   HttpClient httpClient,
                                   LlmLoggingInterceptor llmLoggingInterceptor,
                                   LlmCallLogService llmCallLogService,
                                   TokenUsageService tokenUsageService,
                                   JsonUtil jsonUtil) {
        this.agentRepository = agentRepository;
        this.llmRepository = llmRepository;
        this.memoryEntityRepository = memoryEntityRepository;
        this.luceneSearcher = luceneSearcher;
        this.embeddingService = embeddingService;
        this.httpClient = httpClient;
        this.llmLoggingInterceptor = llmLoggingInterceptor;
        this.llmCallLogService = llmCallLogService;
        this.tokenUsageService = tokenUsageService;
        this.jsonUtil = jsonUtil;
    }

    @PostConstruct
    public void init() throws IOException {
        this.promptTemplate = promptResource.getContentAsString(StandardCharsets.UTF_8);
        this.consolidationPromptTemplate = consolidationPromptResource.getContentAsString(StandardCharsets.UTF_8);
    }

    /**
     * 结合相似记忆决策新记忆的写入方式：插入/跳过/更新已有/删除已有，并抽取新记忆结构
     */
    public MemoryWriteDecision decide(Long agentId, String type, String content,
                                      List<MemoryNodeDTO> similarMemories, Long conversationId) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new IllegalArgumentException("智能体不存在"));
        Llm secondaryLlm = llmRepository.findById(agent.getSecondaryLlmId())
                .orElseThrow(() -> new IllegalArgumentException("辅助LLM配置不存在"));

        String similar = similarMemories == null ? "" : similarMemories.stream()
                .map(node -> "- [" + node.getId() + "] (" + node.getType() + ") " + node.getContent())
                .collect(Collectors.joining("\n"));
        String userPrompt = PromptTemplate.build(promptTemplate, Map.of(
                "type", type,
                "content", content,
                "similarMemories", similar,
                "existingEntities", buildReferenceEntities(agentId, content)
        ));

        LlmClient client = buildLlmClient(secondaryLlm, agentId, conversationId);
        StructuredExecutor executor = new StructuredExecutor(client);
        StructuredChatRequest<MemoryWriteDecision> request = StructuredChatRequest.<MemoryWriteDecision>builder()
                .messages(List.of(Message.builder()
                        .role(Message.ROLE_USER)
                        .content(userPrompt)
                        .build()))
                .responseType(MemoryWriteDecision.class)
                .toolName("decide_memory_write")
                .temperature(0.1)
                .maxTokens(secondaryLlm.getMaxTokens())
                .build();

        MemoryWriteDecision result = executor.execute(request).extract();
        if (result.getType() == null) {
            result.setType(type);
        }
        if (result.getContent() == null || result.getContent().isBlank()) {
            result.setContent(content);
        }
        return result;
    }

    /**
     * 对一条已抽样记忆及其候选做保守的离线合并决策，失败由调用方按 KEEP_BOTH 处理。
     */
    public MemoryConsolidationDecision decideConsolidation(Long agentId, MemoryNodeDTO target,
                                                            List<MemoryNodeDTO> candidates) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new IllegalArgumentException("智能体不存在"));
        Llm secondaryLlm = llmRepository.findById(agent.getSecondaryLlmId())
                .orElseThrow(() -> new IllegalArgumentException("辅助LLM配置不存在"));

        String candidateMemories = candidates.stream()
                .map(node -> "- [" + node.getId() + "] (" + node.getType() + ") " + node.getContent())
                .collect(Collectors.joining("\n"));
        String userPrompt = PromptTemplate.build(consolidationPromptTemplate, Map.of(
                "targetId", target.getId().toString(),
                "targetType", target.getType(),
                "targetContent", target.getContent(),
                "candidateMemories", candidateMemories));

        LlmClient client = buildLlmClient(secondaryLlm, agentId, null);
        StructuredExecutor executor = new StructuredExecutor(client);
        StructuredChatRequest<MemoryConsolidationDecision> request =
                StructuredChatRequest.<MemoryConsolidationDecision>builder()
                        .messages(List.of(Message.builder()
                                .role(Message.ROLE_USER)
                                .content(userPrompt)
                                .build()))
                        .responseType(MemoryConsolidationDecision.class)
                        .toolName("consolidate_memory")
                        .temperature(0.1)
                        .maxTokens(secondaryLlm.getMaxTokens())
                        .build();
        return executor.execute(request).extract();
    }

    private String buildReferenceEntities(Long agentId, String content) {
        long count = memoryEntityRepository.countByAgentId(agentId);
        List<MemoryEntity> entities;
        if (count < MAX_REFERENCE_ENTITIES) {
            // 实体数小于MAX_REFERENCE_ENTITIES，直接全量加载
            entities = memoryEntityRepository.findByAgentId(agentId);
        } else {
            // 实体数不小于MAX_REFERENCE_ENTITIES，检索最相关的200个实体
            Agent agent = agentRepository.findById(agentId).orElse(null);
            float[] vector = null;
            if (agent != null && agent.getEmbeddingModelId() != null) {
                List<float[]> results = embeddingService.embed(agent.getEmbeddingModelId(), List.of(content));
                if (!results.isEmpty()) {
                    vector = results.get(0);
                }
            }
            List<Long> entityIds = luceneSearcher.searchRelationEntityIds(
                    agentId, content, vector, MAX_REFERENCE_ENTITIES * 2, MAX_REFERENCE_ENTITIES);
            entities = memoryEntityRepository.findAllById(entityIds);
        }
        if (entities.isEmpty()) {
            return "";
        }
        return entities.stream()
                .map(MemoryEntity::getName)
                .distinct()
                .map(name -> "- " + name)
                .collect(Collectors.joining("\n"));
    }

    private LlmClient buildLlmClient(Llm llm, Long agentId, Long conversationId) {
        ModelInfo modelInfo = ModelInfo.builder()
                .provider("openai")
                .model(llm.getModel())
                .endpoint(llm.getEndpointUrl())
                .sk(llm.getSk())
                .maxTokens(llm.getMaxTokens())
                .contextLength(llm.getContextLength())
                .capabilities(CapabilityUtil.parse(llm.getCapabilities()))
                .build();
        TokenUsageContext tokenUsageContext = new TokenUsageContext(
                llm.getId(), agentId, conversationId, null, llm.getModel(), "memory");
        return OpenAiLlmClient.builder()
                .modelInfo(modelInfo)
                .httpClient(httpClient)
                .interceptors(List.of(
                        llmLoggingInterceptor,
                        new LlmCallRecordInterceptor(new TokenUsageAccumulator(), llmCallLogService, tokenUsageService, tokenUsageContext, jsonUtil),
                        new ConfigurableRetryInterceptor(llm)))
                .build();
    }
}
