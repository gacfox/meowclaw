package com.gacfox.meowclaw.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gacfox.meowclaw.dto.notification.PlatformMessageDTO;
import com.gacfox.meowclaw.service.notification.PlatformMessageService;
import com.gacfox.proarc.agentic.agent.AgentContext;
import com.gacfox.proarc.agentic.tool.ToolRegistry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PlatformMessageToolTest {
    private final PlatformMessageService messageService = mock(PlatformMessageService.class);
    private final PlatformMessageTool tool = new PlatformMessageTool(messageService);

    @Test
    void schemaRequiresTitleAndContentWithoutSender() throws Exception {
        ToolRegistry registry = new ToolRegistry();
        registry.register(tool);

        JsonNode schema = new ObjectMapper().readTree(
                registry.getAgenticTool(PlatformMessageTool.TOOL_NAME).getJsonSchema());
        List<String> required = new ArrayList<>();
        schema.at("/function/parameters/required").forEach(node -> required.add(node.asText()));

        assertThat(required).containsExactlyInAnyOrder("title", "content");
        assertThat(schema.at("/function/parameters/properties").has("from")).isFalse();
    }

    @Test
    void sendsUsingNumericAgentIdFromContext() {
        PlatformMessageDTO message = new PlatformMessageDTO();
        message.setId(42L);
        when(messageService.send(7L, "标题", "正文")).thenReturn(message);

        String result = tool.send(param(), context(7));

        assertThat(result).contains("42");
        verify(messageService).send(7L, "标题", "正文");
    }

    @Test
    void rejectsMissingOrInvalidAgentContext() {
        assertThat(tool.send(param(), null)).startsWith("Error:");
        assertThat(tool.send(param(), context("7"))).startsWith("Error:");
        assertThat(tool.send(param(), context(1.5))).startsWith("Error:");
        assertThat(tool.send(param(), context(0L))).startsWith("Error:");
        verify(messageService, never()).send(any(), any(), any());
    }

    @Test
    void returnsServiceValidationErrorsToModel() {
        when(messageService.send(7L, "标题", "正文")).thenThrow(new IllegalArgumentException("站内信标题不能为空"));

        String result = tool.send(param(), context(7L));

        assertThat(result).isEqualTo("Error: 站内信标题不能为空");
    }

    private SendPlatformMessageParam param() {
        return new SendPlatformMessageParam("标题", "正文");
    }

    private AgentContext context(Object agentId) {
        return AgentContext.builder()
                .messages(new ArrayList<>())
                .variables(new ConcurrentHashMap<>(Map.of("agentId", agentId)))
                .build();
    }
}
