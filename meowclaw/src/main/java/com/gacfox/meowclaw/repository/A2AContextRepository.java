package com.gacfox.meowclaw.repository;

import com.gacfox.meowclaw.entity.A2AContext;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface A2AContextRepository extends JpaRepository<A2AContext, String> {
    Optional<A2AContext> findByConversationId(Long conversationId);

    List<A2AContext> findByAgentId(Long agentId);

    void deleteByConversationId(Long conversationId);
}
