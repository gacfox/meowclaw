package com.gacfox.meowclaw.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "mc_a2a_task")
public class A2ATask {
    @Id
    @Column(name = "task_id", length = 255)
    private String taskId;

    @Column(name = "context_id", length = 255)
    private String contextId;

    @Column(name = "state", length = 64, nullable = false)
    private String state;

    @Column(name = "status_timestamp", nullable = false)
    private Instant statusTimestamp;

    @Column(name = "task_data", nullable = false, columnDefinition = "TEXT")
    private String taskData;

    @Column(name = "finalized_at")
    private Instant finalizedAt;
}
