package com.gacfox.meowclaw.service.model;

import com.gacfox.meowclaw.dto.model.LlmTestRequest;
import com.gacfox.meowclaw.dto.model.LlmTestResultDTO;
import com.gacfox.proarc.agentic.client.LlmClient;
import com.gacfox.proarc.agentic.model.openai.Choice;
import com.gacfox.proarc.agentic.model.openai.Message;
import com.gacfox.proarc.agentic.model.openai.ModelResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.netty.http.client.HttpClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class LlmTestServiceTest {
    private LlmTestService service;
    private LlmClient client;

    @BeforeEach
    void setUp() {
        service = spy(new LlmTestService(mock(HttpClient.class)));
        client = mock(LlmClient.class);
        doReturn(client).when(service).createClient(any(LlmTestRequest.class));
    }

    @Test
    void returnsResponsePreviewAndDuration() {
        when(client.blockingChat(any())).thenReturn(ModelResponse.builder()
                .choices(List.of(Choice.builder()
                        .message(Message.builder().content("OK").build())
                        .build()))
                .build());

        LlmTestResultDTO result = service.test(request());

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getContent()).isEqualTo("OK");
        assertThat(result.getDurationMs()).isNotNegative();
        assertThat(result.getErrorMessage()).isNull();
    }

    @Test
    void acceptsValidResponseWithoutTextContent() {
        when(client.blockingChat(any())).thenReturn(ModelResponse.builder().build());

        LlmTestResultDTO result = service.test(request());

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getContent()).isNull();
    }

    @Test
    void rejectsNullResponse() {
        when(client.blockingChat(any())).thenReturn(null);

        LlmTestResultDTO result = service.test(request());

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getErrorMessage()).contains("有效响应");
    }

    @Test
    void convertsProviderFailureToResult() {
        when(client.blockingChat(any())).thenThrow(new IllegalStateException("HTTP 401"));

        LlmTestResultDTO result = service.test(request());

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getErrorMessage()).isEqualTo("HTTP 401");
        assertThat(result.getDurationMs()).isNotNegative();
    }

    private LlmTestRequest request() {
        return new LlmTestRequest("http://localhost/v1/chat/completions", "secret", "test-model");
    }
}
