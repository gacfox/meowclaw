package com.gacfox.meowclaw.service.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gacfox.meowclaw.interceptor.agent.AgentLoggingInterceptor;
import com.gacfox.meowclaw.interceptor.llm.LlmLoggingInterceptor;
import com.gacfox.meowclaw.repository.AgentRepository;
import com.gacfox.meowclaw.repository.LlmRepository;
import com.gacfox.meowclaw.service.guardrail.GuardrailPolicyEngine;
import com.gacfox.meowclaw.service.guardrail.GuardrailPolicyService;
import com.gacfox.meowclaw.service.memory.MemoryService;
import com.gacfox.meowclaw.service.observability.LlmCallLogService;
import com.gacfox.meowclaw.service.observability.TokenUsageService;
import com.gacfox.meowclaw.tool.ImageToolResult;
import com.gacfox.meowclaw.util.JsonUtil;
import com.gacfox.proarc.agentic.tool.ToolRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import reactor.core.publisher.Flux;
import reactor.netty.http.client.HttpClient;

import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class ChatServiceSubagentNotificationTest {

    @Test
    void idleParentStartsAutomaticNotificationBatch() {
        SubagentRegistry registry = new SubagentRegistry();
        registry.register(1L, new ChildHandle(11L, 100L, "任务", CompletableFuture.completedFuture("结果")));
        ChatService service = spy(service(registry));
        doReturn(Flux.empty()).when(service).chat(anyLong(), anyString(), anyList(), isNull(), eq("SUBAGENT_RESULT"));

        service.onSubagentCompleted(1L);

        verify(service).chat(eq(1L), anyString(), anyList(), isNull(), eq("SUBAGENT_RESULT"));
    }

    @Test
    void pendingOrSuppressedResultsDoNotStartAutomaticBatch() {
        SubagentRegistry registry = new SubagentRegistry();
        registry.register(1L, new ChildHandle(11L, 100L, "等待中", new CompletableFuture<>()));
        registry.register(2L, new ChildHandle(21L, 200L, "已停止", CompletableFuture.completedFuture("停止")));
        registry.suppressNotifications(2L);
        ChatService service = spy(service(registry));

        service.onSubagentCompleted(1L);
        service.onSubagentCompleted(2L);

        verify(service, never()).chat(anyLong(), anyString(), anyList(), isNull(), eq("SUBAGENT_RESULT"));
    }

    private ChatService service(SubagentRegistry registry) {
        ObjectMapper objectMapper = new ObjectMapper();
        return new ChatService(mock(ConversationService.class), mock(ChatPersistenceService.class),
                mock(AgentRepository.class), mock(LlmRepository.class), mock(ToolRegistry.class),
                mock(HttpClient.class), mock(AgentLoggingInterceptor.class), mock(SystemPromptService.class),
                mock(LlmLoggingInterceptor.class), mock(TitleGenerationRegistryService.class),
                mock(LlmCallLogService.class), mock(TokenUsageService.class), mock(ContextCompressionService.class),
                mock(ChatAttachmentService.class), mock(MemoryService.class), mock(GuardrailPolicyService.class),
                registry, new SubagentResultFormatter(new ClassPathResource("prompt/subagent-result-prompt.md")),
                objectMapper, new JsonUtil(objectMapper), mock(GuardrailPolicyEngine.class),
                mock(ImageToolResult.class), mock(ImagePreprocessingService.class));
    }
}
