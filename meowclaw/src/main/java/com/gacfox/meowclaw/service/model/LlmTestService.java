package com.gacfox.meowclaw.service.model;

import com.gacfox.meowclaw.dto.model.LlmTestRequest;
import com.gacfox.meowclaw.dto.model.LlmTestResultDTO;
import com.gacfox.proarc.agentic.client.LlmClient;
import com.gacfox.proarc.agentic.client.OpenAiLlmClient;
import com.gacfox.proarc.agentic.model.ChatRequest;
import com.gacfox.proarc.agentic.model.openai.Message;
import com.gacfox.proarc.agentic.model.openai.ModelInfo;
import com.gacfox.proarc.agentic.model.openai.ModelResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.netty.http.client.HttpClient;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 语言模型连接测试服务
 */
@Service
public class LlmTestService {
    private static final int TEST_MAX_TOKENS = 64;
    private static final int CONTENT_PREVIEW_MAX_CHARS = 200;

    private final HttpClient httpClient;

    @Autowired
    public LlmTestService(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    public LlmTestResultDTO test(LlmTestRequest request) {
        long startedAt = System.nanoTime();
        try {
            ChatRequest chatRequest = ChatRequest.builder()
                    .messages(List.of(Message.builder()
                            .role(Message.ROLE_USER).content("请仅回复 OK").build()))
                    .maxTokens(TEST_MAX_TOKENS)
                    .build();
            ModelResponse response = createClient(request).blockingChat(chatRequest);
            if (response == null) {
                return new LlmTestResultDTO(false, null, elapsedMillis(startedAt), "模型未返回有效响应");
            }
            return new LlmTestResultDTO(true, preview(response.extractBlockingContent()),
                    elapsedMillis(startedAt), null);
        } catch (Exception e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return new LlmTestResultDTO(false, null, elapsedMillis(startedAt), message);
        }
    }

    LlmClient createClient(LlmTestRequest request) {
        ModelInfo modelInfo = ModelInfo.builder()
                .provider("openai")
                .model(request.getModel())
                .endpoint(request.getEndpointUrl())
                .sk(request.getSk())
                .maxTokens(TEST_MAX_TOKENS)
                .build();
        return OpenAiLlmClient.builder()
                .modelInfo(modelInfo)
                .httpClient(httpClient)
                .build();
    }

    private static long elapsedMillis(long startedAt) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
    }

    private static String preview(String content) {
        if (content == null || content.isBlank()) {
            return null;
        }
        String stripped = content.strip();
        return stripped.length() <= CONTENT_PREVIEW_MAX_CHARS
                ? stripped : stripped.substring(0, CONTENT_PREVIEW_MAX_CHARS) + "...";
    }
}
