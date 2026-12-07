package com.gacfox.meowclaw.service.chat;

import com.gacfox.proarc.agentic.prompt.PromptTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * 子智能体结果通知模板渲染器
 */
@Component
public class SubagentResultFormatter {
    private final String template;

    @Autowired
    public SubagentResultFormatter(@Value("classpath:prompt/subagent-result-prompt.md") Resource resource) {
        try (InputStream input = resource.getInputStream()) {
            template = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("加载子智能体结果通知模板失败", e);
        }
    }

    public String format(List<ChildHandle> children) {
        List<Map<String, Object>> results = IntStream.range(0, children.size())
                .mapToObj(index -> {
                    ChildHandle child = children.get(index);
                    return Map.<String, Object>of(
                            "index", index + 1,
                            "description", child.getDescription(),
                            "childConversationId", child.getChildConversationId(),
                            "content", child.getFuture().join());
                })
                .toList();
        return PromptTemplate.build(template, Map.of("results", results)).strip();
    }
}
