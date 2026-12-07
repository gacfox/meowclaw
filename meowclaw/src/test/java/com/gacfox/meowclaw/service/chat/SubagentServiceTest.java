package com.gacfox.meowclaw.service.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.entity.Conversation;
import com.gacfox.proarc.agentic.agent.AgentContext;
import com.gacfox.meowclaw.repository.AgentRepository;
import com.gacfox.meowclaw.repository.AgentSubagentRelationRepository;
import com.gacfox.meowclaw.repository.ConversationRepository;
import com.gacfox.meowclaw.util.JsonUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SubagentServiceTest {
    private ConversationRepository conversationRepository;
    private AgentRepository agentRepository;
    private AgentSubagentRelationRepository relationRepository;
    private SubagentRegistry subagentRegistry;
    private ChatService chatService;
    private SubagentService service;
    private Conversation parent;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        conversationRepository = mock(ConversationRepository.class);
        agentRepository = mock(AgentRepository.class);
        relationRepository = mock(AgentSubagentRelationRepository.class);
        subagentRegistry = new SubagentRegistry();
        chatService = mock(ChatService.class);
        ObjectProvider<ChatService> chatServiceProvider = mock(ObjectProvider.class);
        when(chatServiceProvider.getObject()).thenReturn(chatService);
        when(chatService.chat(anyLong(), anyString(), anyList())).thenReturn(Flux.empty());
        service = new SubagentService(conversationRepository, agentRepository, relationRepository,
                subagentRegistry, new SubagentResultFormatter(new ClassPathResource("prompt/subagent-result-prompt.md")),
                chatServiceProvider, new JsonUtil(new ObjectMapper()));
        parent = new Conversation();
        parent.setId(1L);
        parent.setAgentId(2L);
        when(conversationRepository.findById(1L)).thenReturn(Optional.of(parent));
        when(conversationRepository.save(any())).thenAnswer(invocation -> {
            Conversation child = invocation.getArgument(0);
            child.setId(100L);
            return child;
        });
    }

    @Test
    void professionalSubagentUsesTargetAgentAndNoAllowedToolsOverride() {
        Agent professional = professionalAgent(true);
        when(agentRepository.findById(8L)).thenReturn(Optional.of(professional));
        when(relationRepository.existsByParentAgentIdAndSubagentId(2L, 8L)).thenReturn(true);

        String result = service.spawnProfessional(1L, "call-1", "审查代码", "审查", 8L);

        ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
        verify(conversationRepository).save(captor.capture());
        assertThat(captor.getValue().getAgentId()).isEqualTo(8L);
        assertThat(captor.getValue().getAllowedTools()).isNull();
        assertThat(captor.getValue().getParentConversationId()).isEqualTo(1L);
        assertThat(result).contains("专业子智能体", "代码审查员");
    }

    @Test
    void generalSubagentKeepsParentAgentAndToolWhitelist() {
        service.spawn(1L, "call-1", "搜索资料", "搜索", List.of("read", "grep"));

        ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
        verify(conversationRepository).save(captor.capture());
        assertThat(captor.getValue().getAgentId()).isEqualTo(2L);
        assertThat(captor.getValue().getAllowedTools()).isEqualTo("[\"read\",\"grep\"]");
    }

    @Test
    void rejectsProfessionalSubagentWithoutAuthorization() {
        when(agentRepository.findById(8L)).thenReturn(Optional.of(professionalAgent(true)));
        when(relationRepository.existsByParentAgentIdAndSubagentId(2L, 8L)).thenReturn(false);

        assertThatThrownBy(() -> service.spawnProfessional(1L, "call-1", "任务", "任务", 8L))
                .hasMessageContaining("未添加该专业子智能体");
        verify(conversationRepository, never()).save(any());
    }

    @Test
    void rejectsProfessionalSubagentThatIsNotExposed() {
        when(agentRepository.findById(8L)).thenReturn(Optional.of(professionalAgent(false)));

        assertThatThrownBy(() -> service.spawnProfessional(1L, "call-1", "任务", "任务", 8L))
                .hasMessageContaining("未允许作为子智能体");
        verify(conversationRepository, never()).save(any());
    }

    @Test
    void spawnReturnsImmediatelyWhileChildIsStillRunning() {
        when(chatService.chat(anyLong(), anyString(), anyList())).thenReturn(Flux.never());

        String result = service.spawn(1L, "call-1", "搜索资料", "搜索", List.of("read"));

        assertThat(result).contains("已异步启动", "完成后系统都会自动通知");
        assertThat(subagentRegistry.childrenOf(1L)).hasSize(1);
        verify(chatService, never()).onSubagentCompleted(anyLong());
    }

    @Test
    void childCompletionNotifiesParentWithoutUserInput() {
        service.spawn(1L, "call-1", "搜索资料", "搜索", List.of("read"));

        verify(chatService).onSubagentCompleted(1L);
    }

    @Test
    void waitConsumesCompletedResultsOnce() {
        subagentRegistry.register(1L,
                new ChildHandle(11L, 100L, "任务", CompletableFuture.completedFuture("结果")));

        String result = service.awaitChildren(1L, context(1L));

        assertThat(result).contains("任务", "结果");
        assertThat(subagentRegistry.childrenOf(1L)).isEmpty();
        assertThat(service.awaitChildren(1L, context(1L))).contains("没有需要等待");
    }

    @Test
    void waitCanBeInterruptedByStopRequest() {
        subagentRegistry.register(1L, new ChildHandle(11L, 100L, "任务", new CompletableFuture<>()));
        AgentContext context = context(1L);
        context.requestStop();

        String result = service.awaitChildren(1L, context);

        assertThat(result).contains("停止");
        assertThat(subagentRegistry.childrenOf(1L)).hasSize(1);
    }

    private AgentContext context(Long conversationId) {
        return AgentContext.builder()
                .messages(new ArrayList<>())
                .variables(new ConcurrentHashMap<>(Map.of("conversationId", conversationId)))
                .build();
    }

    private Agent professionalAgent(boolean allowed) {
        Agent agent = new Agent();
        agent.setId(8L);
        agent.setName("代码审查员");
        agent.setAllowAsSubagent(allowed);
        return agent;
    }
}
