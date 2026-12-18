package com.gacfox.meowclaw.service.memory;

import com.gacfox.meowclaw.dto.memory.MemoryConsolidationConfigDTO;
import com.gacfox.meowclaw.dto.memory.MemoryConsolidationTriggerType;
import com.gacfox.meowclaw.dto.memory.UpdateMemoryConsolidationConfigRequest;
import com.gacfox.meowclaw.service.system.SystemConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MemoryConsolidationConfigServiceTest {
    private final Map<String, String> values = new HashMap<>();
    private MemoryConsolidationConfigService service;

    @BeforeEach
    void setUp() {
        SystemConfigService systemConfigService = mock(SystemConfigService.class);
        when(systemConfigService.get(anyString(), any())).thenAnswer(invocation ->
                values.getOrDefault(invocation.getArgument(0), invocation.getArgument(1)));
        doAnswer(invocation -> {
            values.put(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(systemConfigService).set(anyString(), anyString());
        service = new MemoryConsolidationConfigService(systemConfigService);
    }

    @Test
    void defaultsToDisabledDailyCron() {
        MemoryConsolidationConfigDTO config = service.getConfig();
        assertThat(config.isEnabled()).isFalse();
        assertThat(config.getTriggerType()).isEqualTo(MemoryConsolidationTriggerType.CRON);
        assertThat(config.getCronExpression()).isEqualTo("0 0 3 * * *");
        assertThat(config.getIntervalMinutes()).isEqualTo(1440);
    }

    @Test
    void savesFixedIntervalConfiguration() {
        UpdateMemoryConsolidationConfigRequest request = request(
                MemoryConsolidationTriggerType.FIXED_INTERVAL, "0 0 3 * * *", 60);
        MemoryConsolidationConfigDTO config = service.updateConfig(request);
        assertThat(config.isEnabled()).isTrue();
        assertThat(config.getTriggerType()).isEqualTo(MemoryConsolidationTriggerType.FIXED_INTERVAL);
        assertThat(config.getIntervalMinutes()).isEqualTo(60);
        assertThat(service.getConfig().isEnabled()).isTrue();
        assertThat(values.get(MemoryConsolidationConfigService.TRIGGER_TYPE_KEY)).isEqualTo("FIXED_INTERVAL");
    }

    @Test
    void rejectsInvalidCronAndTooShortInterval() {
        assertThatThrownBy(() -> service.updateConfig(request(
                MemoryConsolidationTriggerType.CRON, "invalid", 60)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cron");
        assertThatThrownBy(() -> service.updateConfig(request(
                MemoryConsolidationTriggerType.FIXED_INTERVAL, "0 0 3 * * *", 9)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("10 分钟");
    }

    @Test
    void ignoresInvalidHiddenTriggerFields() {
        MemoryConsolidationConfigDTO intervalConfig = service.updateConfig(request(
                MemoryConsolidationTriggerType.FIXED_INTERVAL, "invalid", 60));
        assertThat(intervalConfig.getCronExpression()).isEqualTo("0 0 3 * * *");
        MemoryConsolidationConfigDTO cronConfig = service.updateConfig(request(
                MemoryConsolidationTriggerType.CRON, "0 0 4 * * *", 0));
        assertThat(cronConfig.getIntervalMinutes()).isEqualTo(60);
    }

    private UpdateMemoryConsolidationConfigRequest request(MemoryConsolidationTriggerType type,
                                                            String cron, int interval) {
        UpdateMemoryConsolidationConfigRequest request = new UpdateMemoryConsolidationConfigRequest();
        request.setEnabled(true);
        request.setTriggerType(type);
        request.setCronExpression(cron);
        request.setIntervalMinutes(interval);
        return request;
    }
}
