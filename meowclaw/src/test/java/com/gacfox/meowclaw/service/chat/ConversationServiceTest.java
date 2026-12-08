package com.gacfox.meowclaw.service.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gacfox.meowclaw.converter.*;
import com.gacfox.meowclaw.dto.chat.ConversationDTO;
import com.gacfox.meowclaw.dto.project.ProjectDTO;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.entity.Conversation;
import com.gacfox.meowclaw.entity.Project;
import com.gacfox.meowclaw.repository.*;
import com.gacfox.meowclaw.service.guardrail.GuardrailPolicyService;
import com.gacfox.meowclaw.util.JsonUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConversationServiceTest {
    private ConversationRepository conversationRepository;
    private ChatEventBatchRepository batchRepository;
    private AgentRepository agentRepository;
    private ProjectRepository projectRepository;
    private ProjectConverter projectConverter;
    private ConversationService service;
    private Map<Long, Conversation> conversations;

    @BeforeEach
    void setUp() {
        conversationRepository = mock(ConversationRepository.class);
        batchRepository = mock(ChatEventBatchRepository.class);
        agentRepository = mock(AgentRepository.class);
        projectRepository = mock(ProjectRepository.class);
        projectConverter = mock(ProjectConverter.class);
        conversations = new HashMap<>();
        ObjectMapper objectMapper = new ObjectMapper();
        ConversationConverter conversationConverter = mock(ConversationConverter.class);
        when(conversationConverter.toDTO(any(Conversation.class)))
                .thenAnswer(invocation -> new ConversationDTO());
        service = new ConversationService(conversationRepository, mock(MessageRepository.class), batchRepository,
                mock(ChatEventRepository.class), mock(ContextRecapRepository.class), agentRepository,
                conversationConverter, mock(ConversationHistoryConverter.class),
                mock(ChatEventBatchConverter.class), mock(ChatEventConverter.class),
                mock(GuardrailPolicyService.class), projectRepository, projectConverter,
                mock(com.gacfox.meowclaw.repository.A2AContextRepository.class),
                mock(com.gacfox.meowclaw.repository.A2ATaskRepository.class),
                objectMapper, new JsonUtil(objectMapper));
        when(conversationRepository.save(any(Conversation.class))).thenAnswer(invocation -> {
            Conversation conversation = invocation.getArgument(0);
            if (conversation.getId() == null) conversation.setId(10L);
            conversations.put(conversation.getId(), conversation);
            return conversation;
        });
        when(conversationRepository.findById(any())).thenAnswer(invocation ->
                Optional.ofNullable(conversations.get(invocation.getArgument(0))));
    }

    @Test
    void ungroupedListHonorsRequestedConversationType() {
        PageRequest pageRequest = PageRequest.of(0, 20);
        when(conversationRepository.findByAgentIdAndPinnedFalseAndProjectIdIsNullAndTypeOrderByUpdatedAtDesc(
                1L, "CHAT", pageRequest)).thenReturn(new PageImpl<>(List.of()));

        service.listByAgent(1L, "CHAT", true, 1, 20);

        verify(conversationRepository).findByAgentIdAndPinnedFalseAndProjectIdIsNullAndTypeOrderByUpdatedAtDesc(
                1L, "CHAT", pageRequest);
    }

    @Test
    void sidebarGroupsQueryOnlyChatConversations() {
        Project project = project(3L, "/workspace/agent/projects/3");
        when(projectRepository.findByAgentIdOrderByCreatedAtAsc(1L)).thenReturn(List.of(project));
        when(projectConverter.toDTO(project)).thenReturn(new ProjectDTO());

        service.sidebarGroups(1L);

        verify(conversationRepository).findByAgentIdAndPinnedTrueAndTypeOrderByUpdatedAtDesc(1L, "CHAT");
        verify(conversationRepository).findByProjectIdAndTypeOrderByUpdatedAtDesc(3L, "CHAT");
    }

    @Test
    void createInProjectInitializesCwd() {
        Project project = project(3L, "/workspace/agent/projects/3");
        when(projectRepository.findById(3L)).thenReturn(Optional.of(project));

        service.create(1L, "CHAT", 3L);

        assertThat(conversations.get(10L).getContextJson())
                .contains("/workspace/agent/projects/3");
    }

    @Test
    void moveInAndOutResetCwd() {
        Conversation conversation = new Conversation();
        conversation.setId(10L);
        conversation.setAgentId(1L);
        conversations.put(10L, conversation);
        Project project = project(3L, "/workspace/agent/projects/3");
        when(projectRepository.findById(3L)).thenReturn(Optional.of(project));
        Agent agent = new Agent();
        agent.setId(1L);
        agent.setWorkspaceFolder("/workspace/agent");
        when(agentRepository.findById(1L)).thenReturn(Optional.of(agent));

        service.moveToProject(10L, 3L);
        assertThat(conversation.getProjectId()).isEqualTo(3L);
        assertThat(conversation.getContextJson()).contains("/workspace/agent/projects/3");

        service.moveToProject(10L, null);
        assertThat(conversation.getProjectId()).isNull();
        assertThat(conversation.getContextJson()).contains("/workspace/agent");
    }

    private Project project(Long id, String path) {
        Project project = new Project();
        project.setId(id);
        project.setAgentId(1L);
        project.setPath(path);
        return project;
    }
}
