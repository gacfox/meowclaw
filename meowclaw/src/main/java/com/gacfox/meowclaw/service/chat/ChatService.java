package com.gacfox.meowclaw.service.chat;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gacfox.meowclaw.dto.chat.ChatAttachmentDTO;
import com.gacfox.meowclaw.dto.chat.ChatEventDTO;
import com.gacfox.meowclaw.dto.chat.PromptContextDTO;
import com.gacfox.meowclaw.dto.memory.MemoryNodeDTO;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.entity.ChatEventBatch;
import com.gacfox.meowclaw.entity.Conversation;
import com.gacfox.meowclaw.entity.Llm;
import com.gacfox.meowclaw.interceptor.agent.*;
import com.gacfox.meowclaw.interceptor.llm.*;
import com.gacfox.meowclaw.repository.AgentRepository;
import com.gacfox.meowclaw.repository.LlmRepository;
import com.gacfox.meowclaw.service.guardrail.GuardrailPolicyEngine;
import com.gacfox.meowclaw.service.guardrail.GuardrailPolicyService;
import com.gacfox.meowclaw.service.memory.MemoryService;
import com.gacfox.meowclaw.service.observability.LlmCallLogService;
import com.gacfox.meowclaw.service.observability.TokenUsageService;
import com.gacfox.meowclaw.tool.ImageToolResult;
import com.gacfox.meowclaw.util.CapabilityUtil;
import com.gacfox.meowclaw.util.JsonUtil;
import com.gacfox.proarc.agentic.agent.AgentContext;
import com.gacfox.proarc.agentic.agent.ConvergenceMode;
import com.gacfox.proarc.agentic.agent.ReActAgentExecutor;
import com.gacfox.proarc.agentic.agent.ToolInvocation;
import com.gacfox.proarc.agentic.client.LlmClient;
import com.gacfox.proarc.agentic.client.OpenAiLlmClient;
import com.gacfox.proarc.agentic.model.ChatRequest;
import com.gacfox.proarc.agentic.model.openai.Message;
import com.gacfox.proarc.agentic.model.openai.ModelInfo;
import com.gacfox.proarc.agentic.model.openai.ModelResponse;
import com.gacfox.proarc.agentic.tool.ToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;
import reactor.netty.http.client.HttpClient;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ChatService {
    private static final String TYPE_USER = "USER";
    private static final String TYPE_SUBAGENT_RESULT = "SUBAGENT_RESULT";
    private static final String SUBAGENT_RESULT_CONTENT = "子智能体任务已完成，结果已由系统自动发送给主智能体。";

    private final ObjectMapper objectMapper;
    private final JsonUtil jsonUtil;
    private final GuardrailPolicyEngine guardrailPolicyEngine;
    private final ImageToolResult imageToolResult;
    private final ImagePreprocessingService imagePreprocessingService;
    private final ConversationService conversationService;
    private final ChatPersistenceService chatPersistenceService;
    private final AgentRepository agentRepository;
    private final LlmRepository llmRepository;
    private final ToolRegistry toolRegistry;
    private final HttpClient httpClient;
    private final AgentLoggingInterceptor agentLoggingInterceptor;
    private final SystemPromptService systemPromptService;
    private final LlmLoggingInterceptor llmLoggingInterceptor;
    private final TitleGenerationRegistryService titleGenerationRegistryService;
    private final LlmCallLogService llmCallLogService;
    private final TokenUsageService tokenUsageService;
    private final ContextCompressionService contextCompressionService;
    private final ChatAttachmentService chatAttachmentService;
    private final MemoryService memoryService;
    private final GuardrailPolicyService guardrailPolicyService;
    private final SubagentRegistry subagentRegistry;
    private final SubagentResultFormatter subagentResultFormatter;

    @Autowired
    public ChatService(ConversationService conversationService,
                       ChatPersistenceService chatPersistenceService,
                       AgentRepository agentRepository,
                       LlmRepository llmRepository,
                       ToolRegistry toolRegistry,
                       HttpClient httpClient,
                       AgentLoggingInterceptor agentLoggingInterceptor,
                       SystemPromptService systemPromptService,
                       LlmLoggingInterceptor llmLoggingInterceptor,
                       TitleGenerationRegistryService titleGenerationRegistryService,
                       LlmCallLogService llmCallLogService,
                       TokenUsageService tokenUsageService,
                       ContextCompressionService contextCompressionService,
                       ChatAttachmentService chatAttachmentService,
                       MemoryService memoryService,
                       GuardrailPolicyService guardrailPolicyService,
                       SubagentRegistry subagentRegistry,
                       SubagentResultFormatter subagentResultFormatter,
                       ObjectMapper objectMapper,
                       JsonUtil jsonUtil,
                       GuardrailPolicyEngine guardrailPolicyEngine,
                       ImageToolResult imageToolResult,
                       ImagePreprocessingService imagePreprocessingService) {
        this.objectMapper = objectMapper;
        this.jsonUtil = jsonUtil;
        this.guardrailPolicyEngine = guardrailPolicyEngine;
        this.imageToolResult = imageToolResult;
        this.imagePreprocessingService = imagePreprocessingService;
        this.conversationService = conversationService;
        this.chatPersistenceService = chatPersistenceService;
        this.agentRepository = agentRepository;
        this.llmRepository = llmRepository;
        this.toolRegistry = toolRegistry;
        this.httpClient = httpClient;
        this.agentLoggingInterceptor = agentLoggingInterceptor;
        this.systemPromptService = systemPromptService;
        this.llmLoggingInterceptor = llmLoggingInterceptor;
        this.titleGenerationRegistryService = titleGenerationRegistryService;
        this.llmCallLogService = llmCallLogService;
        this.tokenUsageService = tokenUsageService;
        this.contextCompressionService = contextCompressionService;
        this.chatAttachmentService = chatAttachmentService;
        this.memoryService = memoryService;
        this.guardrailPolicyService = guardrailPolicyService;
        this.subagentRegistry = subagentRegistry;
        this.subagentResultFormatter = subagentResultFormatter;
    }

    private final Map<Long, ActiveRun> activeRuns = new ConcurrentHashMap<>();

    /**
     * 进行中的会话执行：事件流与协作式停止入口
     */
    public record ChatRun(String runId, Flux<ChatEventDTO> events) {
    }

    private static final class ActiveRun {
        private final String runId = UUID.randomUUID().toString();
        private final Sinks.Many<ChatEventDTO> sink = Sinks.many().replay().all();
        private final InterjectionQueue interjections = new InterjectionQueue();
        private final AtomicBoolean stopRequested = new AtomicBoolean();
        private final AtomicInteger eventOrder = new AtomicInteger(0);
        private volatile AgentContext context;
        private volatile Long batchId;
        private volatile PendingApproval pendingApproval;
    }

    /**
     * 进行中的工具调用审批：执行器线程阻塞在future上直至用户决定或执行被中断
     */
    private static final class PendingApproval {
        private final Long eventId;
        private final Long conversationId;
        private final Long parentConversationId;
        private final String toolCallId;
        private final String toolName;
        private final String toolArguments;
        private final String policyName;
        private final int matchedRuleIndex;
        private final CompletableFuture<GuardrailInterceptor.ApprovalOutcome> future = new CompletableFuture<>();

        private PendingApproval(Long eventId, Long conversationId, Long parentConversationId, String toolCallId,
                                String toolName, String toolArguments, String policyName, int matchedRuleIndex) {
            this.eventId = eventId;
            this.conversationId = conversationId;
            this.parentConversationId = parentConversationId;
            this.toolCallId = toolCallId;
            this.toolName = toolName;
            this.toolArguments = toolArguments;
            this.policyName = policyName;
            this.matchedRuleIndex = matchedRuleIndex;
        }
    }

    public Flux<ChatEventDTO> chat(Long conversationId, String userContent, List<String> images) {
        return chat(conversationId, userContent, images, null);
    }

    public Flux<ChatEventDTO> chat(Long conversationId, String userContent, List<String> images, String reasoningEffort) {
        return chat(conversationId, userContent, images, reasoningEffort, TYPE_USER);
    }

    Flux<ChatEventDTO> chat(Long conversationId, String userContent, List<String> images,
                            String reasoningEffort, String batchType) {
        return chatWithRunId(conversationId, userContent, images, reasoningEffort, batchType).events();
    }

    /**
     * 启动聊天并返回本次运行的唯一标识，供外部协议精确停止同一次执行。
     */
    public ChatRun chatWithRunId(Long conversationId, String userContent, List<String> images) {
        return chatWithRunId(conversationId, userContent, images, null, TYPE_USER);
    }

    private ChatRun chatWithRunId(Long conversationId, String userContent, List<String> images,
                                  String reasoningEffort, String batchType) {
        ActiveRun run = new ActiveRun();
        if (activeRuns.putIfAbsent(conversationId, run) != null) {
            return new ChatRun(run.runId, Flux.just(ChatEventDTO.builder()
                    .type("error").content("当前会话正在执行中，请稍后再试").build()));
        }
        Schedulers.boundedElastic().schedule(() ->
                startChat(conversationId, userContent, images, batchType, run, reasoningEffort));
        return new ChatRun(run.runId, run.sink.asFlux());
    }

    /**
     * 子任务完成后主动通知父会话；父会话空闲时立即启动系统续跑批次
     */
    public void onSubagentCompleted(Long parentConversationId) {
        startPendingSubagentNotification(parentConversationId);
    }

    private void startPendingSubagentNotification(Long conversationId) {
        if (activeRuns.containsKey(conversationId)
                || !subagentRegistry.hasPendingAutomaticNotification(conversationId)) {
            return;
        }
        chat(conversationId, SUBAGENT_RESULT_CONTENT, List.of(), null, TYPE_SUBAGENT_RESULT)
                .subscribe(null, e -> log.warn("子任务结果自动续跑失败: conversationId={}", conversationId, e));
    }

    /**
     * 受理运行中文本插嘴并广播排队事件。queued事件只存在于当前运行的内存流，实际注入时才持久化
     *
     * @return 插嘴ID；会话未运行或已停止受理时返回null
     */
    public String interject(Long conversationId, String content) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("插嘴内容不能为空");
        }
        ActiveRun run = activeRuns.get(conversationId);
        if (run == null) {
            return null;
        }
        synchronized (run.interjections) {
            PendingInterjection interjection = run.interjections.submit(content.trim());
            if (interjection == null) {
                return null;
            }
            emitRunEvent(run, ChatEventDTO.builder()
                    .type("interjection_queued")
                    .content(interjection.getContent())
                    .interjectionId(interjection.getId())
                    .build());
            return interjection.getId();
        }
    }

    /**
     * 取消仍在队列中的插嘴；已进入注入阶段的消息不能撤回
     */
    public boolean cancelInterjection(Long conversationId, String interjectionId) {
        ActiveRun run = activeRuns.get(conversationId);
        if (run == null) {
            return false;
        }
        synchronized (run.interjections) {
            InterjectionCancelResult result = run.interjections.cancel(interjectionId);
            if (result == InterjectionCancelResult.CANCELLED) {
                emitRunEvent(run, ChatEventDTO.builder()
                        .type("interjection_cancelled")
                        .interjectionId(interjectionId)
                        .build());
            }
            return result == InterjectionCancelResult.CANCELLED
                    || result == InterjectionCancelResult.ALREADY_CANCELLED;
        }
    }

    /**
     * 关闭插嘴受理并广播所有未注入消息的取消事件
     */
    private void closeInterjections(ActiveRun run) {
        synchronized (run.interjections) {
            for (PendingInterjection interjection : run.interjections.closeAndCancelAll()) {
                emitRunEvent(run, ChatEventDTO.builder()
                        .type("interjection_cancelled")
                        .interjectionId(interjection.getId())
                        .build());
            }
        }
    }

    /**
     * 订阅指定会话正在执行中的事件流，用于刷新或切换会话后重连；会话未在执行时返回空流
     */
    public Flux<ChatEventDTO> watch(Long conversationId) {
        ActiveRun run = activeRuns.get(conversationId);
        return run != null ? run.sink.asFlux() : Flux.empty();
    }

    /**
     * 当前正在执行中的会话ID列表
     */
    public List<Long> runningConversationIds() {
        return List.copyOf(activeRuns.keySet());
    }

    /**
     * 请求停止指定会话正在执行的批次，当前LLM输出或工具执行结束后尽快终止，已产生的内容正常落库
     *
     * @return true表示停止请求已受理，false表示会话未在执行中
     */
    public boolean stop(Long conversationId) {
        return stop(conversationId, null);
    }

    /**
     * 按运行标识停止会话，expectedRunId 不为空时仅停止同一次执行，避免误伤后续会话任务。
     */
    public boolean stop(Long conversationId, String expectedRunId) {
        ActiveRun run = activeRuns.get(conversationId);
        boolean mismatchedRun = expectedRunId != null && !expectedRunId.equals(run.runId);
        if (run == null || mismatchedRun) {
            return false;
        }
        closeInterjections(run);
        run.stopRequested.set(true);
        AgentContext context = run.context;
        if (context != null) {
            context.requestStop();
        }
        PendingApproval pending = run.pendingApproval;
        if (pending != null && pending.future.complete(GuardrailInterceptor.ApprovalOutcome.INTERRUPTED)) {
            settleApprovalEvent(run, pending, "interrupted");
        }
        subagentRegistry.suppressNotifications(conversationId);
        for (ChildHandle child : subagentRegistry.childrenOf(conversationId)) {
            if (!child.getFuture().isDone()) {
                stop(child.getChildConversationId());
            }
        }
        return true;
    }

    /**
     * 用户对进行中的工具调用审批做出决定
     *
     * @return true表示决定已受理，false表示审批不存在或已处理
     */
    public boolean decideApproval(Long conversationId, String toolCallId, boolean approved) {
        ActiveRun run = activeRuns.get(conversationId);
        PendingApproval pending = run == null ? null : run.pendingApproval;
        if (pending == null || !pending.toolCallId.equals(toolCallId)) {
            return false;
        }
        GuardrailInterceptor.ApprovalOutcome outcome = approved
                ? GuardrailInterceptor.ApprovalOutcome.APPROVED : GuardrailInterceptor.ApprovalOutcome.REJECTED;
        if (!pending.future.complete(outcome)) {
            return false;
        }
        settleApprovalEvent(run, pending, approved ? "approved" : "rejected");
        return true;
    }

    /**
     * 安全护栏审批入口：持久化并广播审批事件后阻塞执行器线程，直至用户决定或执行被中断
     */
    private GuardrailInterceptor.ApprovalOutcome awaitApproval(ActiveRun run, Long batchId, Long conversationId,
                                                               ToolInvocation invocation, String policyName, int matchedRuleIndex) {
        Long parentConversationId = conversationService.getParentConversationId(conversationId);
        Long childConversationId = parentConversationId != null ? conversationId : null;
        String content = approvalContent("pending", policyName, matchedRuleIndex, null, childConversationId);
        Long eventId = chatPersistenceService.saveChatEvent(batchId, run.eventOrder.getAndIncrement(),
                "approval", content, invocation.getToolName(), invocation.getToolCallId(), invocation.getArguments());
        PendingApproval pending = new PendingApproval(eventId, conversationId, parentConversationId,
                invocation.getToolCallId(), invocation.getToolName(), invocation.getArguments(), policyName, matchedRuleIndex);
        run.pendingApproval = pending;
        ChatEventDTO dto = ChatEventDTO.builder()
                .id(eventId).type("approval").toolCallId(pending.toolCallId)
                .toolName(pending.toolName).toolArguments(pending.toolArguments).content(content).build();
        emitRunEvent(run, dto);
        broadcastApprovalToAncestors(conversationId, dto);
        try {
            return pending.future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return GuardrailInterceptor.ApprovalOutcome.INTERRUPTED;
        } catch (ExecutionException e) {
            log.warn("审批等待异常: conversationId={}", conversationId, e);
            return GuardrailInterceptor.ApprovalOutcome.INTERRUPTED;
        } finally {
            run.pendingApproval = null;
        }
    }

    /**
     * 审批落定：更新事件内容并广播最终状态；子智能体的审批同步广播到父会话事件流
     */
    private void settleApprovalEvent(ActiveRun run, PendingApproval pending, String decision) {
        Long childConversationId = pending.parentConversationId != null ? pending.conversationId : null;
        String content = approvalContent(decision, pending.policyName, pending.matchedRuleIndex,
                System.currentTimeMillis(), childConversationId);
        try {
            chatPersistenceService.updateChatEventContent(pending.eventId, content);
        } catch (Exception e) {
            log.warn("审批事件更新失败: eventId={}", pending.eventId, e);
        }
        ChatEventDTO dto = ChatEventDTO.builder()
                .id(pending.eventId).type("approval").toolCallId(pending.toolCallId)
                .toolName(pending.toolName).toolArguments(pending.toolArguments).content(content).build();
        emitRunEvent(run, dto);
        broadcastApprovalToAncestors(pending.conversationId, dto);
    }

    /**
     * 将任意深度的子任务审批广播到全部祖先会话，确保根会话可以处理嵌套审批
     */
    private void broadcastApprovalToAncestors(Long conversationId, ChatEventDTO dto) {
        Set<Long> visited = new HashSet<>();
        Long ancestorId = conversationService.getParentConversationId(conversationId);
        while (ancestorId != null && visited.add(ancestorId)) {
            ActiveRun ancestorRun = activeRuns.get(ancestorId);
            if (ancestorRun != null) {
                emitRunEvent(ancestorRun, dto);
            }
            ancestorId = conversationService.getParentConversationId(ancestorId);
        }
    }

    private String approvalContent(String decision, String policyName, int matchedRuleIndex, Long decidedAt,
                                   Long childConversationId) {
        try {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("decision", decision);
            map.put("policyName", policyName);
            map.put("matchedRuleIndex", matchedRuleIndex);
            map.put("decidedAt", decidedAt);
            if (childConversationId != null) {
                map.put("childConversationId", childConversationId);
            }
            return jsonUtil.dump(map);
        } catch (Exception e) {
            return "{\"decision\":\"" + decision + "\"}";
        }
    }

    /**
     * 创建子任务事件（running状态）并广播到父会话事件流，返回事件ID
     */
    public Long createSubagentEvent(Long parentConversationId, String toolCallId, Long childConversationId,
                                    String description, Agent professionalAgent) {
        ActiveRun run = activeRuns.get(parentConversationId);
        if (run == null || run.batchId == null) {
            return null;
        }
        String content = subagentContent(childConversationId, description, "running", professionalAgent);
        Long eventId = chatPersistenceService.saveChatEvent(run.batchId, run.eventOrder.getAndIncrement(),
                "subagent", content, null, toolCallId, null);
        emitRunEvent(run, ChatEventDTO.builder()
                .id(eventId).type("subagent").toolCallId(toolCallId).content(content).build());
        return eventId;
    }

    /**
     * 子任务落定：更新事件内容并广播最终状态到父会话事件流
     */
    public void settleSubagentEvent(Long parentConversationId, Long eventId, String toolCallId, Long childConversationId,
                                    String description, String status, Agent professionalAgent) {
        String content = subagentContent(childConversationId, description, status, professionalAgent);
        if (eventId != null) {
            try {
                chatPersistenceService.updateChatEventContent(eventId, content);
            } catch (Exception e) {
                log.warn("子任务事件更新失败: eventId={}", eventId, e);
            }
        }
        ActiveRun run = activeRuns.get(parentConversationId);
        if (run == null || eventId == null) {
            return;
        }
        emitRunEvent(run, ChatEventDTO.builder()
                .id(eventId).type("subagent").toolCallId(toolCallId).content(content).build());
    }

    private String subagentContent(Long childConversationId, String description, String status,
                                   Agent professionalAgent) {
        try {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("childConversationId", childConversationId);
            map.put("description", description);
            map.put("status", status);
            if (professionalAgent != null) {
                map.put("agentId", professionalAgent.getId());
                map.put("agentName", professionalAgent.getName());
            }
            return jsonUtil.dump(map);
        } catch (Exception e) {
            return "{\"status\":\"" + status + "\"}";
        }
    }

    /**
     * 向执行中会话广播事件，失败重试以吸收多生产者并发发射
     */
    private static void emitRunEvent(ActiveRun run, ChatEventDTO event) {
        while (true) {
            Sinks.EmitResult result = run.sink.tryEmitNext(event);
            if (result != Sinks.EmitResult.FAIL_NON_SERIALIZED) {
                return;
            }
        }
    }

    private void startChat(Long conversationId, String userContent, List<String> images, String batchType,
                           ActiveRun run, String reasoningEffort) {
        Sinks.Many<ChatEventDTO> runSink = run.sink;
        Long batchId = null;
        try {
            boolean hasImages = images != null && !images.isEmpty();
            boolean blankContent = userContent == null || userContent.isBlank();
            if (blankContent && !hasImages) {
                throw new IllegalArgumentException("消息内容不能为空");
            }
            Conversation conv = conversationService.getById(conversationId);
            Agent agent = agentRepository.findById(conv.getAgentId())
                    .orElseThrow(() -> new IllegalArgumentException("智能体不存在"));
            Llm llm = llmRepository.findById(agent.getLlmId())
                    .orElseThrow(() -> new IllegalArgumentException("LLM配置不存在"));
            Llm secondaryLlm = llmRepository.findById(agent.getSecondaryLlmId())
                    .orElseThrow(() -> new IllegalArgumentException("辅助LLM配置不存在"));
            if (hasImages && !hasVisionCapability(llm)) {
                throw new IllegalArgumentException("当前模型不支持图片输入");
            }

            tryProactiveCompression(conversationId, secondaryLlm, runSink);

            List<ChatAttachmentDTO> attachments = chatAttachmentService.store(images);
            String attachmentsJson = attachments.isEmpty() ? null
                    : jsonUtil.dump(attachments);
            ChatEventBatch batch = chatPersistenceService.createBatch(
                    conversationId, userContent == null ? "" : userContent, attachmentsJson, batchType);
            batchId = batch.getId();
            run.batchId = batchId;

            TokenUsageAccumulator tokenAccum = new TokenUsageAccumulator();
            tokenAccum.setPromptTokensListener(tokens -> emitRunEvent(run, ChatEventDTO.builder()
                    .type("context_usage")
                    .contextPromptTokens(tokens)
                    .contextLength(llm.getContextLength())
                    .build()));
            LlmClient llmClient = buildMainLlmClient(llm, batchId, conv, tokenAccum);
            LlmClient secondaryLlmClient = buildAuxiliaryLlmClient(secondaryLlm, batchId, conv);

            List<String> toolNames;
            if (SubagentService.TYPE_SUBAGENT.equals(conv.getType())
                    && conv.getAllowedTools() != null && !conv.getAllowedTools().isBlank()) {
                toolNames = new ArrayList<>(parseJsonArray(conv.getAllowedTools(), jsonUtil));
            } else {
                toolNames = new ArrayList<>(parseJsonArray(agent.getEnabledTools(), jsonUtil));
                toolNames.addAll(parseJsonArray(agent.getEnabledMcpTools(), jsonUtil));
            }
            toolNames.removeIf(name -> {
                if (toolRegistry.getAgenticTool(name) == null) {
                    log.warn("工具未注册，已从启用列表忽略: {}", name);
                    return true;
                }
                return false;
            });
            toolNames.sort(String::compareTo);
            ReActAgentExecutor executor = buildExecutor(llmClient, toolNames, run, batchId, conversationId);

            AgentContext context = buildAgentContext(batchId, agent, conv, llm, userContent,
                    attachments, toolNames, llmClient, reasoningEffort);
            run.context = context;
            if (run.stopRequested.get()) {
                context.requestStop();
            }
            boolean isFirstBatch = TYPE_USER.equals(batchType)
                    && (conv.getTitle() == null || conv.getTitle().isBlank());

            executeAgent(context, executor, batchId, conversationId,
                    userContent == null ? "" : userContent, llm, secondaryLlm, secondaryLlmClient, tokenAccum, isFirstBatch, run);
        } catch (Exception e) {
            log.error("Chat execution failed for conversation {}", conversationId, e);
            if (batchId != null) {
                chatPersistenceService.failBatch(batchId, e.getMessage());
            }
            closeInterjections(run);
            runSink.tryEmitError(e);
            activeRuns.remove(conversationId);
        }
    }

    private void tryProactiveCompression(Long conversationId, Llm llm,
                                         Sinks.Many<ChatEventDTO> sink) {
        if (!"VERY_LOW".equals(conversationService.getContextStatus(conversationId))) {
            return;
        }
        try {
            if (contextCompressionService.proactivelyCompress(conversationId, llm,
                    conversationService.getContextPromptTokens(conversationId))) {
                sink.tryEmitNext(ChatEventDTO.builder().type("context_compression")
                        .content("系统已进行主动上下文压缩，以继续执行当前任务。").build());
            }
        } catch (Exception compressionError) {
            log.warn("Proactive context compression failed for conversation {}", conversationId, compressionError);
        }
    }

    private LlmClient buildMainLlmClient(Llm llm, Long batchId, Conversation conv,
                                         TokenUsageAccumulator tokenAccum) {
        TokenUsageContext tokenUsageContext = new TokenUsageContext(
                llm.getId(), conv.getAgentId(), conv.getId(), batchId, llm.getModel(), "agent");
        return OpenAiLlmClient.builder()
                .modelInfo(buildModelInfo(llm))
                .httpClient(httpClient)
                .interceptors(List.of(llmLoggingInterceptor,
                        new LlmCallRecordInterceptor(tokenAccum, llmCallLogService, tokenUsageService, tokenUsageContext, jsonUtil),
                        new MultimodalToolResultInterceptor(imageToolResult, imagePreprocessingService),
                        new ConfigurableRetryInterceptor(llm)))
                .build();
    }

    private LlmClient buildAuxiliaryLlmClient(Llm llm, Long batchId, Conversation conv) {
        TokenUsageContext tokenUsageContext = new TokenUsageContext(
                llm.getId(), conv.getAgentId(), conv.getId(), batchId, llm.getModel(), "title");
        return OpenAiLlmClient.builder()
                .modelInfo(buildModelInfo(llm))
                .httpClient(httpClient)
                .interceptors(List.of(llmLoggingInterceptor,
                        new LlmCallRecordInterceptor(new TokenUsageAccumulator(), llmCallLogService, tokenUsageService, tokenUsageContext, jsonUtil),
                        new ConfigurableRetryInterceptor(llm)))
                .build();
    }

    private ReActAgentExecutor buildExecutor(LlmClient llmClient, List<String> toolNames,
                                             ActiveRun run, Long batchId, Long conversationId) {
        GuardrailInterceptor guardrailInterceptor = new GuardrailInterceptor(guardrailPolicyService,
                (invocation, policyName, matchedRuleIndex) ->
                        awaitApproval(run, batchId, conversationId, invocation, policyName, matchedRuleIndex),
                objectMapper, guardrailPolicyEngine);
        UserInterjectionInterceptor interjectionInterceptor = new UserInterjectionInterceptor(run.interjections,
                (context, interjection) -> injectInterjection(run, batchId, context, interjection));
        return ReActAgentExecutor.builder()
                .defaultLlmClient(llmClient)
                .toolRegistry(toolRegistry)
                .defaultToolNames(toolNames)
                .interceptors(List.of(new SubagentResultInterceptor(subagentRegistry, subagentResultFormatter), interjectionInterceptor,
                        new LoopIterationReminderInterceptor(), agentLoggingInterceptor))
                .toolCallInterceptors(List.of(new ToolCallIdStashInterceptor(), guardrailInterceptor))
                .maxIterations(Integer.MAX_VALUE)
                .convergenceMode(ConvergenceMode.NO_TOOL_CALL)
                .build();
    }

    /**
     * 将插嘴加入实际模型上下文，并持久化、广播正式用户消息事件
     */
    private void injectInterjection(ActiveRun run, Long batchId, AgentContext context,
                                    PendingInterjection interjection) {
        context.getMessages().add(Message.builder()
                .role(Message.ROLE_USER)
                .content(interjection.getContent())
                .build());
        Long eventId = chatPersistenceService.saveChatEvent(batchId, run.eventOrder.getAndIncrement(),
                "user_message", interjection.getContent(), null, null, null);
        emitRunEvent(run, ChatEventDTO.builder()
                .id(eventId)
                .type("user_message")
                .content(interjection.getContent())
                .interjectionId(interjection.getId())
                .build());
    }

    private AgentContext buildAgentContext(Long batchId, Agent agent, Conversation conv, Llm llm, String userContent,
                                           List<ChatAttachmentDTO> attachments, List<String> toolNames,
                                           LlmClient llmClient, String reasoningEffort) {
        String workspaceFolder = agent.getWorkspaceFolder();
        Map<String, Object> variables = new HashMap<>(16);
        if (workspaceFolder != null && !workspaceFolder.isBlank()) {
            variables.put("workspacePath", workspaceFolder);
        }
        String currentCwd = workspaceFolder;
        String contextJson = conv.getContextJson();
        if (contextJson != null && !contextJson.isBlank()) {
            try {
                JsonNode node = objectMapper.readTree(contextJson);
                JsonNode cwdNode = node.get("cwd");
                if (cwdNode != null && cwdNode.isTextual()) {
                    currentCwd = cwdNode.asText();
                }
            } catch (Exception ignored) {
            }
        }
        variables.put("cwd", currentCwd);
        variables.put("agentId", agent.getId());
        variables.put("conversationId", conv.getId());
        variables.put("visionSupported", hasVisionCapability(llm));

        if (Boolean.TRUE.equals(agent.getAggressiveMemoryRecall())) {
            try {
                List<MemoryNodeDTO> memories = memoryService.recall(agent.getId(), userContent, 5);
                if (!memories.isEmpty()) {
                    variables.put("recalledMemories", memories.stream()
                            .map(memory -> {
                                StringBuilder line = new StringBuilder("- [")
                                        .append(memory.getType()).append("] ").append(memory.getContent());
                                if (memory.getEntities() != null && !memory.getEntities().isEmpty()) {
                                    line.append("（相关实体：").append(memory.getEntities().stream()
                                            .map(MemoryNodeDTO.MemoryEntityDTO::getName)
                                            .collect(Collectors.joining("、"))).append("）");
                                }
                                return line.toString();
                            })
                            .collect(Collectors.joining("\n")));
                }
            } catch (Exception e) {
                log.warn("激进记忆召回失败，跳过注入: agentId={}, error={}", agent.getId(), e.getMessage());
            }
        }

        PromptContextDTO promptContext = systemPromptService.buildPromptContext(
                agent, conv.getId(), currentCwd, (String) variables.get("recalledMemories"));
        chatPersistenceService.updatePromptContext(batchId, jsonUtil.dump(promptContext));

        Double temperature = llm.getTemperature() != null ? llm.getTemperature() / 100.0 : 0.7;

        List<Message> messages = new ArrayList<>();
        messages.add(Message.builder()
                .role(Message.ROLE_SYSTEM).content(systemPromptService.buildSystemPrompt(agent, toolNames)).build());
        messages.addAll(contextCompressionService.buildMessages(conv.getId()));
        String renderedUserContent = SystemPromptService.renderUserMessage(
                promptContext, userContent == null ? "" : userContent);
        Object userMessageContent = renderedUserContent;
        if (attachments != null && !attachments.isEmpty()) {
            List<Map<String, Object>> parts = new ArrayList<>();
            parts.add(Map.of("type", "text", "text", renderedUserContent));
            parts.addAll(chatAttachmentService.loadImageParts(attachments));
            userMessageContent = parts;
        }
        messages.add(Message.builder()
                .role(Message.ROLE_USER).content(userMessageContent).build());

        return AgentContext.builder()
                .messages(messages)
                .llmClient(llmClient)
                .toolNames(toolNames)
                .temperature(temperature)
                .maxTokens(llm.getMaxTokens())
                .reasoningEffort(resolveReasoningEffort(llm, reasoningEffort, jsonUtil))
                .streaming(true)
                .variables(variables)
                .build();
    }

    private void executeAgent(AgentContext context, ReActAgentExecutor executor, Long batchId, Long conversationId,
                              String userContent,
                              Llm llm, Llm secondaryLlm, LlmClient secondaryLlmClient,
                              TokenUsageAccumulator tokenAccum, boolean isFirstBatch,
                              ActiveRun run) {
        Sinks.Many<ChatEventDTO> sink = run.sink;
        int messageCountBefore = context.getMessages().size();
        AtomicReference<String> completedContent = new AtomicReference<>();

        executor.execute(context)
                .map(response -> switch (response.getType()) {
                    case THINKING -> ChatEventDTO.builder()
                            .type("thinking")
                            .content(response.getContent())
                            .build();
                    case TOOL_CALL -> ChatEventDTO.builder()
                            .type("tool_call")
                            .toolCallId(response.getToolCallId())
                            .toolName(response.getToolName())
                            .toolArguments(response.getToolArguments())
                            .build();
                    case TOOL_RESULT -> ChatEventDTO.builder()
                            .type("tool_result")
                            .toolCallId(response.getToolCallId())
                            .toolName(response.getToolName())
                            .content(response.getContent())
                            .build();
                    case CONTENT -> ChatEventDTO.builder()
                            .type("content")
                            .content(response.getContent())
                            .build();
                    case COMPLETED -> ChatEventDTO.builder()
                            .type("completed")
                            .content(response.getContent())
                            .build();
                    case ERROR -> ChatEventDTO.builder()
                            .type("error")
                            .content(response.getContent())
                            .build();
                    case THINKING_DELTA -> ChatEventDTO.builder()
                            .type("thinking_delta")
                            .content(response.getContent())
                            .build();
                    case CONTENT_DELTA -> ChatEventDTO.builder()
                            .type("content_delta")
                            .content(response.getContent())
                            .build();
                    case STOPPED -> ChatEventDTO.builder()
                            .type("stopped")
                            .content(response.getContent())
                            .build();
                    case SUSPENDED -> ChatEventDTO.builder()
                            .type("suspended")
                            .content(response.getContent())
                            .build();
                })
                // 保持在执行线程串行处理，避免直接注入的user_message越过仍在异步管线中的前序事件
                .doOnNext(event -> {
                    if ("completed".equals(event.getType()) && isFirstBatch && event.getContent() != null) {
                        completedContent.set(event.getContent());
                    }
                    if ("thinking_delta".equals(event.getType()) || "content_delta".equals(event.getType())
                            || "completed".equals(event.getType())) {
                        return;
                    }
                    chatPersistenceService.saveChatEvent(
                            batchId, run.eventOrder.getAndIncrement(), event.getType(),
                            event.getContent(), event.getToolName(), event.getToolCallId(), event.getToolArguments());
                })
                .filter(event -> !"thinking".equals(event.getType()))
                .doOnComplete(() -> {
                    List<Message> newMessages =
                            context.getMessages().subList(messageCountBefore, context.getMessages().size());
                    chatPersistenceService.completeBatch(batchId, conversationId, newMessages,
                            tokenAccum.getInputTokens(), tokenAccum.getOutputTokens(),
                            tokenAccum.getCachedTokens(), tokenAccum.getOutputTokensPerSecond());
                    long promptTokens = tokenAccum.getLastPromptTokens();
                    String contextStatus;
                    Integer contextLength = llm.getContextLength();
                    Integer maxTokens = llm.getMaxTokens();
                    if (maxTokens == null || maxTokens <= 0 || maxTokens > 8192) {
                        maxTokens = 8192;
                    }
                    if (contextLength == null || contextLength <= 0 || promptTokens <= 0) {
                        contextStatus = "NORMAL";
                    } else {
                        int available = contextLength - maxTokens;
                        if (available <= 0) {
                            available = contextLength;
                        }
                        double ratio = (double) promptTokens / available;
                        if (ratio >= 0.93) {
                            contextStatus = "VERY_LOW";
                        } else if (ratio >= 0.82) {
                            contextStatus = "LOW";
                        } else {
                            contextStatus = "NORMAL";
                        }
                    }
                    conversationService.updateContextHealth(conversationId, promptTokens, contextLength, contextStatus);
                    sink.tryEmitNext(ChatEventDTO.builder().type("context_status")
                            .content(contextStatus)
                            .contextPromptTokens(promptTokens)
                            .contextLength(contextLength)
                            .build());
                    try {
                        contextCompressionService.afterBatch(conversationId, batchId, secondaryLlm);
                    } catch (Exception recapError) {
                        log.warn("Rolling context recap failed for conversation {}", conversationId, recapError);
                    }
                    Object cwd = context.getVariables().get("cwd");
                    if (cwd instanceof String cwdStr) {
                        try {
                            conversationService.updateCwd(conversationId, cwdStr);
                        } catch (Exception ignored) {
                        }
                    }
                    if (isFirstBatch && completedContent.get() != null) {
                        CompletableFuture<String> ignored = titleGenerationRegistryService.register(conversationId);
                        Mono.fromRunnable(() -> generateTitle(conversationId, userContent, completedContent.get(), secondaryLlmClient))
                                .subscribeOn(Schedulers.boundedElastic())
                                .subscribe();
                    }
                })
                .doOnError(e -> {
                    log.error("Chat execution error for conversation {}", conversationId, e);
                    closeInterjections(run);
                    chatPersistenceService.failBatch(batchId, e.getMessage());
                })
                .subscribe(event -> emitRunEvent(run, event),
                        e -> {
                            sink.tryEmitError(e);
                            activeRuns.remove(conversationId);
                        },
                        () -> {
                            closeInterjections(run);
                            sink.tryEmitComplete();
                            activeRuns.remove(conversationId);
                            if (!run.stopRequested.get()) {
                                startPendingSubagentNotification(conversationId);
                            }
                        });
    }

    private ModelInfo buildModelInfo(Llm llm) {
        return ModelInfo.builder()
                .provider("openai")
                .model(llm.getModel())
                .endpoint(llm.getEndpointUrl())
                .sk(llm.getSk())
                .maxTokens(llm.getMaxTokens())
                .contextLength(llm.getContextLength())
                .capabilities(CapabilityUtil.parse(llm.getCapabilities()))
                .build();
    }

    private boolean hasVisionCapability(Llm llm) {
        return CapabilityUtil.parse(llm.getCapabilities()).contains("vision");
    }

    private void generateTitle(Long conversationId, String userContent, String answer, LlmClient llmClient) {
        String title;
        try {
            String prompt = "根据以下用户问题和AI回答，生成一个简短的对话标题（不超过20个字，不要加引号，直接输出标题文本）：\n\n"
                    + "用户：" + userContent + "\n\nAI：" + answer;
            ChatRequest request = ChatRequest.builder()
                    .messages(List.of(
                            Message.builder()
                                    .role(Message.ROLE_USER)
                                    .content(prompt)
                                    .build()))
                    .temperature(0.7)
                    .enableThinking(false)
                    .build();
            ModelResponse response = llmClient.blockingChat(request);
            title = response.extractBlockingContent();
            if (title == null || title.isBlank()) {
                title = userContent.length() > 50 ? userContent.substring(0, 50) + "..." : userContent;
            }
        } catch (Exception e) {
            log.warn("Failed to generate title for conversation {}", conversationId, e);
            title = userContent.length() > 50 ? userContent.substring(0, 50) + "..." : userContent;
        }
        if (title.length() > 100) {
            title = title.substring(0, 100);
        }
        String finalTitle = title.trim();
        conversationService.updateTitle(conversationId, finalTitle);
        titleGenerationRegistryService.complete(conversationId, finalTitle);
    }

    /**
     * 解析本次执行的思考强度：优先使用合法的页面选中值，否则依次回退medium、最高内置值、最后一项自定义值；
     * 可选项为空时返回null，保持旧版请求行为
     */
    static String resolveReasoningEffort(Llm llm, String selected, JsonUtil jsonUtil) {
        List<String> options = parseJsonArray(llm.getReasoningEffortOptions(), jsonUtil).stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        if (options.isEmpty()) {
            return null;
        }
        if (selected != null && options.contains(selected.trim())) {
            return selected.trim();
        }
        if (options.contains("medium")) {
            return "medium";
        }
        for (String builtin : List.of("max", "xhigh", "high", "medium", "low", "minimal", "none")) {
            if (options.contains(builtin)) {
                return builtin;
            }
        }
        return options.get(options.size() - 1);
    }

    private static List<String> parseJsonArray(String json, JsonUtil jsonUtil) {
        if (json == null || json.isBlank()) {
            return Collections.emptyList();
        }
        try {
            return jsonUtil.load(json, new TypeReference<>() {
            });
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }
}
