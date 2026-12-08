package com.gacfox.meowclaw.service.a2a;

import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.repository.AgentRepository;
import org.a2aproject.sdk.spec.APIKeySecurityScheme;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.AgentSkill;
import org.a2aproject.sdk.spec.SecurityRequirement;
import org.a2aproject.sdk.spec.TransportProtocol;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
public class A2AAgentCardService {
    private final AgentRepository agentRepository;
    private final A2AConfigService configService;

    @Autowired
    public A2AAgentCardService(AgentRepository agentRepository, A2AConfigService configService) {
        this.agentRepository = agentRepository;
        this.configService = configService;
    }

    @Transactional(readOnly = true)
    public AgentCard getAgentCard(Long agentId) {
        Agent agent = agentRepository.findById(agentId).orElse(null);
        return agent == null ? null : createCard(agent, configService.jsonRpcUrl(agentId));
    }

    /**
     * SDK 内部传输校验使用的默认卡片；外部发现使用按智能体动态生成的卡片。
     */
    public AgentCard getInternalAgentCard() {
        Agent placeholder = new Agent();
        placeholder.setId(0L);
        placeholder.setName("Meowclaw A2A Harness");
        placeholder.setSubagentDescription("Meowclaw A2A 协议服务端");
        return createCard(placeholder, A2AConfigService.DEFAULT_PUBLIC_BASE_URL + "/a2a");
    }

    private AgentCard createCard(Agent agent, String jsonRpcUrl) {
        String description = agent.getSubagentDescription() == null || agent.getSubagentDescription().isBlank()
                ? "由 Meowclaw 托管的智能体，支持文本对话与任务执行。"
                : agent.getSubagentDescription().trim();
        String name = agent.getName() == null || agent.getName().isBlank()
                ? "Meowclaw Agent " + agent.getId()
                : agent.getName();
        AgentSkill skill = AgentSkill.builder()
                .id("meowclaw-agent-" + agent.getId())
                .name(name)
                .description(description)
                .tags(List.of("meowclaw", "chat"))
                .examples(List.of())
                .build();
        return AgentCard.builder()
                .name(name)
                .description(description)
                .version("1.0.0")
                .capabilities(AgentCapabilities.builder()
                        .streaming(true)
                        .pushNotifications(false)
                        .extendedAgentCard(false)
                        .extensions(List.of())
                        .build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(skill))
                .securitySchemes(Map.of(A2AConstants.API_KEY_SCHEME,
                        new APIKeySecurityScheme(APIKeySecurityScheme.Location.HEADER,
                                A2AConstants.API_KEY_HEADER, "Meowclaw 全局 A2A API Key")))
                .securityRequirements(List.of(SecurityRequirement.builder()
                        .scheme(A2AConstants.API_KEY_SCHEME, List.of())
                        .build()))
                .supportedInterfaces(List.of(new AgentInterface(
                        TransportProtocol.JSONRPC.asString(), jsonRpcUrl, null, "1.0")))
                .build();
    }
}
