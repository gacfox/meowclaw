package com.gacfox.meowclaw.dto.a2a;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "智能体的 A2A 接入地址")
public class A2AAgentEndpointDTO {
    private Long agentId;
    private String agentName;
    private String agentCardUrl;
    private String jsonRpcUrl;
}
