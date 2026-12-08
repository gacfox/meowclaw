package com.gacfox.meowclaw.dto.a2a;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "A2A 服务配置")
public class A2AConfigDTO {
    private boolean enabled;
    private String publicBaseUrl;
    private boolean apiKeyConfigured;
    private String apiKeyPrefix;
    private Long apiKeyCreatedAt;
    private List<A2AAgentEndpointDTO> agents;
}
