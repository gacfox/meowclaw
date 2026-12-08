package com.gacfox.meowclaw.controller.a2a;

import com.gacfox.meowclaw.service.a2a.A2AAgentCardService;
import org.a2aproject.sdk.spec.AgentCard;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 按智能体维度暴露 agent card。
 * <p>
 * 认证与"服务是否开启"由 {@link com.gacfox.meowclaw.interceptor.web.AuthInterceptor} 统一裁决，
 * 能进到这里即代表请求已通过 API Key 校验。
 */
@RestController
public class A2AAgentCardController {
    private final A2AAgentCardService agentCardService;

    @Autowired
    public A2AAgentCardController(A2AAgentCardService agentCardService) {
        this.agentCardService = agentCardService;
    }

    @GetMapping(value = "/.well-known/{agentId:[0-9]+}/agent-card.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> getAgentCard(@PathVariable Long agentId)
            throws org.a2aproject.sdk.jsonrpc.common.json.JsonProcessingException {
        AgentCard card = agentCardService.getAgentCard(agentId);
        if (card == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_JSON)
                .body(org.a2aproject.sdk.jsonrpc.common.json.JsonUtil.toJson(card));
    }
}
