package com.gacfox.meowclaw.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "mc_llm")
public class Llm {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "endpoint_url", nullable = false, length = 500)
    private String endpointUrl;

    @Column(name = "sk")
    private String sk;

    @Column(name = "model", nullable = false, length = 100)
    private String model;

    @Column(name = "max_tokens")
    private Integer maxTokens;

    @Column(name = "context_length")
    private Integer contextLength;

    @Column(name = "temperature")
    private Integer temperature;

    @Column(name = "capabilities", length = 255)
    private String capabilities;

    @Column(name = "reasoning_effort_options", columnDefinition = "TEXT")
    private String reasoningEffortOptions;

    @Enumerated(EnumType.STRING)
    @Column(name = "retry_strategy", nullable = false, length = 20)
    private RetryStrategy retryStrategy = RetryStrategy.NONE;

    @Column(name = "max_retries", nullable = false)
    private Integer maxRetries = 0;

    @Column(name = "fixed_delay_ms")
    private Long fixedDelayMs;

    @Column(name = "max_backoff_ms")
    private Long maxBackoffMs;

    @Column(name = "created_at", nullable = false)
    private Long createdAt;

    @Column(name = "updated_at", nullable = false)
    private Long updatedAt;
}
