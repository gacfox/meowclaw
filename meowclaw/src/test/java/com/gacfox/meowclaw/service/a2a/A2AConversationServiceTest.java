package com.gacfox.meowclaw.service.a2a;

import com.gacfox.meowclaw.dto.chat.ConversationDTO;
import com.gacfox.meowclaw.entity.A2AContext;
import com.gacfox.meowclaw.entity.Conversation;
import com.gacfox.meowclaw.repository.A2AContextRepository;
import com.gacfox.meowclaw.service.chat.ConversationService;
import com.gacfox.meowclaw.service.guardrail.GuardrailPolicyService;
import org.a2aproject.sdk.spec.InvalidParamsError;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class A2AConversationServiceTest {
    private A2AContextRepository contextRepository;
    private ConversationService conversationService;
    private GuardrailPolicyService guardrailPolicyService;
    private A2AConversationService service;

    @BeforeEach
    void setUp() {
        contextRepository = mock(A2AContextRepository.class);
        conversationService = mock(ConversationService.class);
        guardrailPolicyService = mock(GuardrailPolicyService.class);
        service = new A2AConversationService(contextRepository, conversationService, guardrailPolicyService);
        when(guardrailPolicyService.getUnlimitedPolicyId()).thenReturn(7L);
    }

    @Test
    void newContextUsesUnlimitedGuardrailPolicy() {
        when(conversationService.create(1L, "CHAT")).thenReturn(new ConversationDTO(
                10L, 1L, null, "CHAT", null, false, null, null, null, 0L, 0L));
        Conversation conversation = new Conversation();
        conversation.setId(10L);
        when(conversationService.getById(10L)).thenReturn(conversation);

        long conversationId = service.getOrCreateConversation(1L, "ctx");

        assertThat(conversationId).isEqualTo(10L);
        verify(guardrailPolicyService).updateConversationPolicy(10L, 7L);
        verify(contextRepository).saveAndFlush(org.mockito.ArgumentMatchers.argThat(
                context -> context.getConversationId().equals(10L) && context.getAgentId().equals(1L)));
    }

    @Test
    void existingContextIsResetToUnlimitedPolicyBeforeNextTask() {
        A2AContext context = new A2AContext("ctx", 1L, 10L, 1L);
        when(contextRepository.findById("ctx")).thenReturn(Optional.of(context));
        when(conversationService.existsById(10L)).thenReturn(true);
        Conversation conversation = new Conversation();
        conversation.setId(10L);
        conversation.setGuardrailPolicyId(3L);
        when(conversationService.getById(10L)).thenReturn(conversation);

        assertThat(service.getOrCreateConversation(1L, "ctx")).isEqualTo(10L);

        verify(guardrailPolicyService).updateConversationPolicy(10L, 7L);
    }

    @Test
    void alreadyUnlimitedContextDoesNotRewritePolicy() {
        A2AContext context = new A2AContext("ctx", 1L, 10L, 1L);
        when(contextRepository.findById("ctx")).thenReturn(Optional.of(context));
        when(conversationService.existsById(10L)).thenReturn(true);
        Conversation conversation = new Conversation();
        conversation.setId(10L);
        conversation.setGuardrailPolicyId(7L);
        when(conversationService.getById(10L)).thenReturn(conversation);

        assertThat(service.getOrCreateConversation(1L, "ctx")).isEqualTo(10L);

        verify(guardrailPolicyService, never()).updateConversationPolicy(10L, 7L);
    }

    @Test
    void contextCannotBeSharedAcrossAgents() {
        when(contextRepository.findById("ctx"))
                .thenReturn(Optional.of(new A2AContext("ctx", 2L, 10L, 1L)));

        assertThatThrownBy(() -> service.getOrCreateConversation(1L, "ctx"))
                .isInstanceOf(InvalidParamsError.class);
    }
}
