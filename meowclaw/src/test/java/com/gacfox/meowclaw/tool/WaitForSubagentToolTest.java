package com.gacfox.meowclaw.tool;

import com.gacfox.meowclaw.service.chat.SubagentService;
import com.gacfox.proarc.agentic.agent.AgentContext;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WaitForSubagentToolTest {
    private final SubagentService subagentService = mock(SubagentService.class);
    private final WaitForSubagentTool tool = new WaitForSubagentTool(subagentService);

    @Test
    void waitsForDirectChildrenOfCurrentConversation() {
        AgentContext context = AgentContext.builder()
                .messages(new ArrayList<>())
                .variables(new ConcurrentHashMap<>(Map.of("conversationId", 1L)))
                .build();
        when(subagentService.awaitChildren(1L, context)).thenReturn("结果");

        assertThat(tool.waitFor(context)).isEqualTo("结果");
        verify(subagentService).awaitChildren(1L, context);
    }

    @Test
    void rejectsContextWithoutConversation() {
        AgentContext context = AgentContext.builder()
                .messages(new ArrayList<>())
                .variables(new ConcurrentHashMap<>())
                .build();

        assertThat(tool.waitFor(context)).contains("not available");
    }
}
