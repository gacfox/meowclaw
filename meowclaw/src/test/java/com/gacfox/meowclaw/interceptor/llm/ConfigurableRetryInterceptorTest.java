package com.gacfox.meowclaw.interceptor.llm;

import com.gacfox.meowclaw.entity.Llm;
import com.gacfox.meowclaw.entity.RetryStrategy;
import com.gacfox.proarc.agentic.client.interceptor.LlmInterceptorChain;
import com.gacfox.proarc.agentic.exception.LlmBadRequestException;
import com.gacfox.proarc.agentic.exception.LlmException;
import com.gacfox.proarc.agentic.exception.LlmNetworkException;
import com.gacfox.proarc.agentic.exception.LlmRetryExhaustedException;
import com.gacfox.proarc.agentic.model.openai.ModelInfo;
import com.gacfox.proarc.agentic.model.openai.ModelRequest;
import com.gacfox.proarc.agentic.model.openai.ModelResponse;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfigurableRetryInterceptorTest {
    private static final ModelRequest REQUEST = ModelRequest.builder().build();
    private static final ModelResponse RESPONSE = ModelResponse.builder().build();
    private static final ModelInfo MODEL_INFO = ModelInfo.builder()
            .provider("openai").model("test-model").build();

    @Test
    void fixedDelayRetriesWithExactInterval() {
        List<Long> delays = new ArrayList<>();
        ConfigurableRetryInterceptor interceptor = new ConfigurableRetryInterceptor(
                llm(RetryStrategy.FIXED, 3, 25), delays::add);
        BlockingChain chain = new BlockingChain(2, networkError());

        ModelResponse response = interceptor.interceptBlocking(REQUEST, MODEL_INFO, chain);

        assertThat(response).isSameAs(RESPONSE);
        assertThat(chain.calls).isEqualTo(3);
        assertThat(delays).containsExactly(25L, 25L);
        assertThat(interceptor.getOrder()).isEqualTo(-200);
    }

    @Test
    void zeroRetriesPassesThroughOriginalError() {
        List<Long> delays = new ArrayList<>();
        ConfigurableRetryInterceptor interceptor = new ConfigurableRetryInterceptor(
                llm(RetryStrategy.FIXED, 0, 25), delays::add);
        LlmException error = networkError();
        BlockingChain chain = new BlockingChain(1, error);

        assertThatThrownBy(() -> interceptor.interceptBlocking(REQUEST, MODEL_INFO, chain))
                .isSameAs(error);
        assertThat(chain.calls).isEqualTo(1);
        assertThat(delays).isEmpty();
    }

    @Test
    void nonRetryableErrorIsNotRetried() {
        ConfigurableRetryInterceptor interceptor = new ConfigurableRetryInterceptor(
                llm(RetryStrategy.FIXED, 3, 0), millis -> {
        });
        LlmException error = new LlmBadRequestException(
                "bad request", null, "openai", "test-model", 400, "{}", null);
        BlockingChain chain = new BlockingChain(1, error);

        assertThatThrownBy(() -> interceptor.interceptBlocking(REQUEST, MODEL_INFO, chain))
                .isSameAs(error);
        assertThat(chain.calls).isEqualTo(1);
    }

    @Test
    void retryExhaustionReportsTotalAttempts() {
        ConfigurableRetryInterceptor interceptor = new ConfigurableRetryInterceptor(
                llm(RetryStrategy.FIXED, 2, 0), millis -> {
        });
        BlockingChain chain = new BlockingChain(3, networkError());

        assertThatThrownBy(() -> interceptor.interceptBlocking(REQUEST, MODEL_INFO, chain))
                .isInstanceOf(LlmRetryExhaustedException.class)
                .satisfies(error -> assertThat(((LlmRetryExhaustedException) error).getAttempts()).isEqualTo(3));
        assertThat(chain.calls).isEqualTo(3);
    }

    @Test
    void exponentialPolicyReusesImmediateZeroBackoff() {
        ConfigurableRetryInterceptor interceptor = new ConfigurableRetryInterceptor(
                llm(RetryStrategy.EXPONENTIAL, 2, 0));
        BlockingChain chain = new BlockingChain(2, networkError());

        ModelResponse response = interceptor.interceptBlocking(REQUEST, MODEL_INFO, chain);

        assertThat(response).isSameAs(RESPONSE);
        assertThat(chain.calls).isEqualTo(3);
    }

    @Test
    void streamingRetriesBeforeFirstChunk() {
        ConfigurableRetryInterceptor interceptor = new ConfigurableRetryInterceptor(
                llm(RetryStrategy.FIXED, 2, 0));
        StreamingChain chain = new StreamingChain(2, networkError(), false);

        StepVerifier.create(interceptor.interceptStreaming(REQUEST, MODEL_INFO, chain))
                .expectNext(RESPONSE)
                .verifyComplete();
        assertThat(chain.calls).isEqualTo(3);
    }

    @Test
    void streamingDoesNotRetryAfterEmittingContent() {
        ConfigurableRetryInterceptor interceptor = new ConfigurableRetryInterceptor(
                llm(RetryStrategy.FIXED, 2, 0));
        LlmException error = networkError();
        StreamingChain chain = new StreamingChain(0, error, true);

        StepVerifier.create(interceptor.interceptStreaming(REQUEST, MODEL_INFO, chain))
                .expectNext(RESPONSE)
                .expectErrorSatisfies(error::equals)
                .verify();
        assertThat(chain.calls).isEqualTo(1);
    }

    private static Llm llm(RetryStrategy strategy, int maxRetries, long delayMillis) {
        Llm llm = new Llm();
        llm.setRetryStrategy(strategy);
        llm.setMaxRetries(maxRetries);
        llm.setFixedDelayMs(delayMillis);
        llm.setMaxBackoffMs(delayMillis);
        return llm;
    }

    private static LlmNetworkException networkError() {
        return new LlmNetworkException("network error", null, "openai", "test-model");
    }

    private static class BlockingChain implements LlmInterceptorChain {
        private final int failures;
        private final LlmException error;
        private int calls;

        private BlockingChain(int failures, LlmException error) {
            this.failures = failures;
            this.error = error;
        }

        @Override
        public ModelResponse nextBlocking(ModelRequest request) {
            calls++;
            if (calls <= failures) {
                throw error;
            }
            return RESPONSE;
        }

        @Override
        public Flux<ModelResponse> nextStreaming(ModelRequest request) {
            throw new UnsupportedOperationException();
        }
    }

    private static class StreamingChain implements LlmInterceptorChain {
        private final int failures;
        private final LlmException error;
        private final boolean emitBeforeError;
        private int calls;

        private StreamingChain(int failures, LlmException error, boolean emitBeforeError) {
            this.failures = failures;
            this.error = error;
            this.emitBeforeError = emitBeforeError;
        }

        @Override
        public ModelResponse nextBlocking(ModelRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Flux<ModelResponse> nextStreaming(ModelRequest request) {
            return Flux.defer(() -> {
                calls++;
                if (emitBeforeError) {
                    return Flux.concat(Flux.just(RESPONSE), Flux.error(error));
                }
                return calls <= failures ? Flux.error(error) : Flux.just(RESPONSE);
            });
        }
    }
}
