package com.gacfox.meowclaw.interceptor.llm;

import com.gacfox.meowclaw.entity.Llm;
import com.gacfox.meowclaw.entity.RetryStrategy;
import com.gacfox.proarc.agentic.client.interceptor.LlmInterceptor;
import com.gacfox.proarc.agentic.client.interceptor.LlmInterceptorChain;
import com.gacfox.proarc.agentic.client.interceptor.builtin.RetryInterceptor;
import com.gacfox.proarc.agentic.exception.LlmException;
import com.gacfox.proarc.agentic.exception.LlmRetryExhaustedException;
import com.gacfox.proarc.agentic.model.openai.ModelInfo;
import com.gacfox.proarc.agentic.model.openai.ModelRequest;
import com.gacfox.proarc.agentic.model.openai.ModelResponse;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongConsumer;

/**
 * 按模型配置执行请求重试，指数退避复用 ProArc 实现。
 */
public class ConfigurableRetryInterceptor implements LlmInterceptor {
    private static final long EXPONENTIAL_BASE_DELAY_MILLIS = 1000;

    private final RetryStrategy strategy;
    private final int maxRetries;
    private final long fixedDelayMillis;
    private final RetryInterceptor exponentialInterceptor;
    private final LongConsumer sleeper;

    public ConfigurableRetryInterceptor(Llm llm) {
        this(llm, ConfigurableRetryInterceptor::sleep);
    }

    ConfigurableRetryInterceptor(Llm llm, LongConsumer sleeper) {
        this.strategy = Objects.requireNonNull(llm.getRetryStrategy(), "retryStrategy");
        this.maxRetries = Objects.requireNonNull(llm.getMaxRetries(), "maxRetries");
        this.fixedDelayMillis = strategy == RetryStrategy.FIXED
                ? Objects.requireNonNull(llm.getFixedDelayMs(), "fixedDelayMs") : 0;
        this.exponentialInterceptor = strategy == RetryStrategy.EXPONENTIAL
                ? new RetryInterceptor(maxRetries, EXPONENTIAL_BASE_DELAY_MILLIS,
                Objects.requireNonNull(llm.getMaxBackoffMs(), "maxBackoffMs")) : null;
        this.sleeper = sleeper;
    }

    @Override
    public ModelResponse interceptBlocking(ModelRequest request, ModelInfo modelInfo, LlmInterceptorChain chain) {
        if (!shouldRetry()) {
            return chain.nextBlocking(request);
        }
        if (exponentialInterceptor != null) {
            return exponentialInterceptor.interceptBlocking(request, modelInfo, chain);
        }
        LlmException lastError = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                return chain.nextBlocking(request);
            } catch (LlmException e) {
                lastError = e;
                if (!e.isRetryable()) {
                    throw e;
                }
                if (attempt == maxRetries) {
                    break;
                }
                sleeper.accept(fixedDelayMillis);
            }
        }
        throw retryExhausted(modelInfo, maxRetries + 1, lastError);
    }

    @Override
    public Flux<ModelResponse> interceptStreaming(ModelRequest request, ModelInfo modelInfo, LlmInterceptorChain chain) {
        if (!shouldRetry()) {
            return chain.nextStreaming(request);
        }
        if (exponentialInterceptor != null) {
            return exponentialInterceptor.interceptStreaming(request, modelInfo, chain);
        }
        AtomicBoolean emitted = new AtomicBoolean();
        return chain.nextStreaming(request)
                .doOnNext(chunk -> emitted.set(true))
                .retryWhen(Retry.withThrowable(companion -> companion
                        .zipWith(Flux.range(1, maxRetries + 1))
                        .flatMap(tuple -> {
                            Throwable error = tuple.getT1();
                            int attempt = tuple.getT2();
                            if (emitted.get()) {
                                return Mono.error(error);
                            }
                            if (!(error instanceof LlmException llmException) || !llmException.isRetryable()) {
                                return Mono.error(error);
                            }
                            if (attempt > maxRetries) {
                                return Mono.error(retryExhausted(modelInfo, attempt, error));
                            }
                            return Mono.delay(Duration.ofMillis(fixedDelayMillis));
                        })));
    }

    @Override
    public int getOrder() {
        return -200;
    }

    private boolean shouldRetry() {
        return strategy != RetryStrategy.NONE && maxRetries > 0;
    }

    private static LlmRetryExhaustedException retryExhausted(ModelInfo modelInfo, int attempts, Throwable lastError) {
        return new LlmRetryExhaustedException(
                "Retry exhausted after " + attempts + " attempts",
                modelInfo.getProvider(), modelInfo.getModel(), attempts, lastError);
    }

    private static void sleep(long millis) {
        if (millis == 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Retry sleep interrupted", e);
        }
    }
}
