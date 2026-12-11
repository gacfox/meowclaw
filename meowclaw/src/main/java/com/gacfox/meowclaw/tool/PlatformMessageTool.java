package com.gacfox.meowclaw.tool;

import com.gacfox.meowclaw.dto.notification.PlatformMessageDTO;
import com.gacfox.meowclaw.service.notification.PlatformMessageService;
import com.gacfox.proarc.agentic.agent.AgentContext;
import com.gacfox.proarc.agentic.tool.AgenticTool;
import com.gacfox.proarc.agentic.tool.AgenticToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 智能体发送站内信工具。
 */
@Component
public class PlatformMessageTool {
    public static final String TOOL_NAME = "send_platform_message";

    private final PlatformMessageService platformMessageService;

    @Autowired
    public PlatformMessageTool(PlatformMessageService platformMessageService) {
        this.platformMessageService = platformMessageService;
    }

    @AgenticTool(name = TOOL_NAME, description = "发送站内信，用于定时任务等情况的结果通知，仅当用户明确要求发送站内信时使用。")
    public String send(@AgenticToolParam(name = "param", description = "站内信标题和正文") SendPlatformMessageParam param,
                       AgentContext context) {
        Object value = context == null || context.getVariables() == null
                ? null : context.getVariables().get("agentId");
        if (!(value instanceof Number number)
                || !Double.isFinite(number.doubleValue())
                || number.doubleValue() != number.longValue()
                || number.longValue() <= 0) {
            return "Error: send_platform_message is not available in this context";
        }
        if (param == null) {
            return "Error: title and content are required";
        }
        try {
            PlatformMessageDTO message = platformMessageService.send(number.longValue(), param.getTitle(), param.getContent());
            return "站内信已发送，ID=" + message.getId();
        } catch (IllegalArgumentException e) {
            return "Error: " + e.getMessage();
        }
    }
}
