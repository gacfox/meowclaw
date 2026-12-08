package com.gacfox.meowclaw.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "mc_a2a_context")
public class A2AContext {
    @Id
    @Column(name = "context_id", length = 255)
    private String contextId;

    @Column(name = "agent_id", nullable = false)
    private Long agentId;

    @Column(name = "conversation_id", nullable = false, unique = true)
    private Long conversationId;

    @Column(name = "created_at", nullable = false)
    private Long createdAt;
}
