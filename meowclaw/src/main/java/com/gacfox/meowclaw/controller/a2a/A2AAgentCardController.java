package com.gacfox.meowclaw.controller.a2a;

import com.gacfox.meowclaw.service.a2a.A2AAgentCardService;
import com.gacfox.meowclaw.service.a2a.A2AConfigService;
import com.gacfox.meowclaw.service.a2a.A2AConstants;
import jakarta.servlet.http.HttpServletRequest;
import org.a2aproject.sdk.spec.AgentCard;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class A2AAgentCardController {
    private final A2AAgentCardService agentCardService;
    private final A2AConfigService configService;

    @Autowired
    public A2AAgentCardController(A2AAgentCardService agentCardService, A2AConfigService configService) {
        this.agentCardService = agentCardService;
        this.configService = configService;
    }

    @GetMapping(value = "/.well-known/{agentId:[0-9]+}/agent-card.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> getAgentCard(@PathVariable Long agentId, HttpServletRequest request)
            throws org.a2aproject.sdk.jsonrpc.common.json.JsonProcessingException {
        if (!configService.isEnabled()
                || !Boolean.TRUE.equals(request.getAttribute(A2AConstants.AUTHENTICATED_ATTRIBUTE))) {
            return ResponseEntity.notFound().build();
        }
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
