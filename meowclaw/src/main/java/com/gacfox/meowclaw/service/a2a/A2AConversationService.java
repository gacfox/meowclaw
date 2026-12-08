package com.gacfox.meowclaw.service.a2a;

import com.gacfox.meowclaw.entity.A2AContext;
import com.gacfox.meowclaw.entity.Conversation;
import com.gacfox.meowclaw.service.chat.ConversationService;
import com.gacfox.meowclaw.service.guardrail.GuardrailPolicyService;
import org.a2aproject.sdk.spec.InvalidParamsError;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Service
public class A2AConversationService {
    private final com.gacfox.meowclaw.repository.A2AContextRepository contextRepository;
    private final ConversationService conversationService;
    private final GuardrailPolicyService guardrailPolicyService;

    @Autowired
    public A2AConversationService(com.gacfox.meowclaw.repository.A2AContextRepository contextRepository,
                                  ConversationService conversationService,
                                  GuardrailPolicyService guardrailPolicyService) {
        this.contextRepository = contextRepository;
        this.conversationService = conversationService;
        this.guardrailPolicyService = guardrailPolicyService;
    }

    @Transactional
    public synchronized long getOrCreateConversation(Long agentId, String contextId) {
        A2AContext existing = contextRepository.findById(contextId).orElse(null);
        if (existing != null) {
            if (!existing.getAgentId().equals(agentId)) {
                throw new InvalidParamsError("contextId 已属于其他智能体");
            }
            if (conversationService.existsById(existing.getConversationId())) {
                bindUnlimitedPolicy(existing.getConversationId());
                return existing.getConversationId();
            }
        }
        long conversationId = conversationService.create(agentId, "CHAT").getId();
        bindUnlimitedPolicy(conversationId);
        long now = System.currentTimeMillis();
        if (existing == null) {
            contextRepository.saveAndFlush(new A2AContext(contextId, agentId, conversationId, now));
        } else {
            existing.setConversationId(conversationId);
            existing.setCreatedAt(now);
            contextRepository.saveAndFlush(existing);
        }
        return conversationId;
    }

    /**
     * A2A 是无人值守通道，始终绑定无限制模式；子智能体通过现有策略继承逻辑同步沿用。
     */
    private void bindUnlimitedPolicy(long conversationId) {
        Long unlimitedPolicyId = guardrailPolicyService.getUnlimitedPolicyId();
        Conversation conversation = conversationService.getById(conversationId);
        if (!Objects.equals(conversation.getGuardrailPolicyId(), unlimitedPolicyId)) {
            guardrailPolicyService.updateConversationPolicy(conversationId, unlimitedPolicyId);
        }
    }

    @Transactional(readOnly = true)
    public long getExistingConversation(Long agentId, String contextId) {
        A2AContext context = contextRepository.findById(contextId)
                .orElseThrow(() -> new InvalidParamsError("contextId 不存在"));
        if (!context.getAgentId().equals(agentId)) {
            throw new InvalidParamsError("contextId 不属于当前智能体");
        }
        return context.getConversationId();
    }
}
