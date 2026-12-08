package com.gacfox.meowclaw.service.a2a;

import com.gacfox.meowclaw.dto.a2a.A2AApiKeyDTO;
import com.gacfox.meowclaw.dto.a2a.UpdateA2AConfigRequest;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.repository.AgentRepository;
import com.gacfox.meowclaw.service.system.SystemConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class A2AConfigServiceTest {
    private final Map<String, String> values = new HashMap<>();
    private A2AConfigService service;

    @BeforeEach
    void setUp() {
        SystemConfigService systemConfigService = mock(SystemConfigService.class);
        when(systemConfigService.get(anyString(), any())).thenAnswer(invocation ->
                values.getOrDefault(invocation.getArgument(0), invocation.getArgument(1)));
        org.mockito.Mockito.doAnswer(invocation -> {
            values.put(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(systemConfigService).set(anyString(), anyString());
        AgentRepository agentRepository = mock(AgentRepository.class);
        Agent agent = new Agent();
        agent.setId(7L);
        agent.setName("研发助手");
        when(agentRepository.findAll(any(Sort.class))).thenReturn(List.of(agent));
        service = new A2AConfigService(systemConfigService, agentRepository);
    }

    @Test
    void generatedKeyIsHashedAndRotationInvalidatesOldKey() {
        A2AApiKeyDTO first = service.generateApiKey();
        assertThat(first.getApiKey()).startsWith("mca2a_");
        assertThat(values.get(A2AConfigService.API_KEY_HASH_KEY)).doesNotContain(first.getApiKey());
        assertThat(service.matchesApiKey(first.getApiKey())).isTrue();
        assertThat(service.matchesApiKey("wrong")).isFalse();

        A2AApiKeyDTO second = service.generateApiKey();
        assertThat(service.matchesApiKey(first.getApiKey())).isFalse();
        assertThat(service.matchesApiKey(second.getApiKey())).isTrue();
        assertThat(service.getConfig().getAgents().get(0).getAgentCardUrl())
                .isEqualTo("http://127.0.0.1:8080/.well-known/7/agent-card.json");
        assertThat(service.getConfig().getAgents().get(0).getJsonRpcUrl())
                .isEqualTo("http://127.0.0.1:8080/a2a/agents/7");
    }

    @Test
    void enablingRequiresKeyAndNormalizesBaseUrl() {
        UpdateA2AConfigRequest request = new UpdateA2AConfigRequest();
        request.setEnabled(true);
        request.setPublicBaseUrl("https://agents.example.com/root/");
        assertThatThrownBy(() -> service.updateConfig(request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("先生成");

        service.generateApiKey();
        service.updateConfig(request);
        assertThat(service.getConfig().isEnabled()).isTrue();
        assertThat(service.getConfig().getPublicBaseUrl()).isEqualTo("https://agents.example.com/root");
    }

    @Test
    void revokeDisablesServiceAndRejectsKey() {
        A2AApiKeyDTO key = service.generateApiKey();
        UpdateA2AConfigRequest request = new UpdateA2AConfigRequest();
        request.setEnabled(true);
        request.setPublicBaseUrl("http://localhost:8080");
        service.updateConfig(request);

        service.revokeApiKey();
        assertThat(service.isEnabled()).isFalse();
        assertThat(service.isApiKeyConfigured()).isFalse();
        assertThat(service.matchesApiKey(key.getApiKey())).isFalse();
    }
}
