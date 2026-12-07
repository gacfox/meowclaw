package com.gacfox.meowclaw.tool;

import com.gacfox.meowclaw.service.chat.SubagentService;
import com.gacfox.proarc.agentic.agent.AgentContext;
import com.gacfox.proarc.agentic.tool.AgenticTool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 主动等待当前会话的全部直接子智能体结束并获取结果
 */
@Component
public class WaitForSubagentTool {
    public static final String TOOL_NAME = "wait_for_subagent";

    private final SubagentService subagentService;

    @Autowired
    public WaitForSubagentTool(SubagentService subagentService) {
        this.subagentService = subagentService;
    }

    @AgenticTool(name = TOOL_NAME, description = "阻塞等待当前会话在调用时已存在的全部直接子智能体执行结束，并一次性获取结果。"
            + "仅当后续工作依赖这些结果时使用；否则继续处理其他工作或结束本轮，子任务完成后系统会自动通知。"
            + "没有子任务时立即返回，等待过程可通过停止当前运行中断。")
    public String waitFor(AgentContext context) {
        Object conversationId = context.getVariables().get("conversationId");
        if (!(conversationId instanceof Number)) {
            return "Error: wait_for_subagent is not available in this context";
        }
        return subagentService.awaitChildren(((Number) conversationId).longValue(), context);
    }
}
