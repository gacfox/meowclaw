package com.gacfox.meowclaw.service.chat;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

class SubagentResultFormatterTest {
    private final SubagentResultFormatter formatter =
            new SubagentResultFormatter(new ClassPathResource("prompt/subagent-result-prompt.md"));

    @Test
    void rendersAllResultsThroughMustacheTemplate() {
        String result = formatter.format(List.of(
                new ChildHandle(11L, 100L, "任务一", CompletableFuture.completedFuture("结果<一>")),
                new ChildHandle(12L, 101L, "任务二", CompletableFuture.completedFuture("结果二"))));

        assertThat(result).startsWith("<subagent_results>").endsWith("</subagent_results>")
                .contains("【子任务1】任务一（子会话ID: 11）", "结果<一>",
                        "【子任务2】任务二（子会话ID: 12）", "结果二");
        assertThat(result.indexOf("任务一")).isLessThan(result.indexOf("任务二"));
    }
}
