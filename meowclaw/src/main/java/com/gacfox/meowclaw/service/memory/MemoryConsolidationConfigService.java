package com.gacfox.meowclaw.service.memory;

import com.gacfox.meowclaw.dto.memory.MemoryConsolidationConfigDTO;
import com.gacfox.meowclaw.dto.memory.MemoryConsolidationTriggerType;
import com.gacfox.meowclaw.dto.memory.UpdateMemoryConsolidationConfigRequest;
import com.gacfox.meowclaw.service.system.SystemConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemoryConsolidationConfigService {
    static final String ENABLED_KEY = "memory.consolidation.enabled";
    static final String TRIGGER_TYPE_KEY = "memory.consolidation.trigger-type";
    static final String CRON_EXPRESSION_KEY = "memory.consolidation.cron-expression";
    static final String INTERVAL_MINUTES_KEY = "memory.consolidation.interval-minutes";
    static final String DEFAULT_CRON_EXPRESSION = "0 0 3 * * *";
    static final int DEFAULT_INTERVAL_MINUTES = 1440;
    static final int MIN_INTERVAL_MINUTES = 10;

    private final SystemConfigService systemConfigService;

    @Autowired
    public MemoryConsolidationConfigService(SystemConfigService systemConfigService) {
        this.systemConfigService = systemConfigService;
    }

    @Transactional(readOnly = true)
    public MemoryConsolidationConfigDTO getConfig() {
        return new MemoryConsolidationConfigDTO(
                Boolean.parseBoolean(systemConfigService.get(ENABLED_KEY, Boolean.FALSE.toString())),
                parseTriggerType(systemConfigService.get(TRIGGER_TYPE_KEY, MemoryConsolidationTriggerType.CRON.name())),
                systemConfigService.get(CRON_EXPRESSION_KEY, DEFAULT_CRON_EXPRESSION),
                parseInterval(systemConfigService.get(INTERVAL_MINUTES_KEY,
                        Integer.toString(DEFAULT_INTERVAL_MINUTES))));
    }

    @Transactional
    public MemoryConsolidationConfigDTO updateConfig(UpdateMemoryConsolidationConfigRequest request) {
        MemoryConsolidationConfigDTO current = getConfig();
        String cronExpression = request.getTriggerType() == MemoryConsolidationTriggerType.CRON
                ? normalizeCron(request.getCronExpression()) : current.getCronExpression();
        int intervalMinutes = request.getTriggerType() == MemoryConsolidationTriggerType.FIXED_INTERVAL
                ? normalizeInterval(request.getIntervalMinutes()) : current.getIntervalMinutes();
        systemConfigService.set(ENABLED_KEY, Boolean.toString(request.getEnabled()));
        systemConfigService.set(TRIGGER_TYPE_KEY, request.getTriggerType().name());
        systemConfigService.set(CRON_EXPRESSION_KEY, cronExpression);
        systemConfigService.set(INTERVAL_MINUTES_KEY, Integer.toString(intervalMinutes));
        return new MemoryConsolidationConfigDTO(
                request.getEnabled(), request.getTriggerType(), cronExpression, intervalMinutes);
    }

    private String normalizeCron(String value) {
        String cronExpression = value == null || value.isBlank() ? DEFAULT_CRON_EXPRESSION : value.trim();
        if (!CronExpression.isValidExpression(cronExpression)) {
            throw new IllegalArgumentException("Cron 表达式无效，应使用“秒 分 时 日 月 周”六段格式");
        }
        return cronExpression;
    }

    private int normalizeInterval(Integer value) {
        int intervalMinutes = value == null ? DEFAULT_INTERVAL_MINUTES : value;
        if (intervalMinutes < MIN_INTERVAL_MINUTES) {
            throw new IllegalArgumentException("固定整理间隔不能小于 " + MIN_INTERVAL_MINUTES + " 分钟");
        }
        return intervalMinutes;
    }

    private MemoryConsolidationTriggerType parseTriggerType(String value) {
        try {
            return MemoryConsolidationTriggerType.valueOf(value);
        } catch (Exception e) {
            return MemoryConsolidationTriggerType.CRON;
        }
    }

    private int parseInterval(String value) {
        try {
            return Math.max(MIN_INTERVAL_MINUTES, Integer.parseInt(value));
        } catch (Exception e) {
            return DEFAULT_INTERVAL_MINUTES;
        }
    }
}
