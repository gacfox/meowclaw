package com.gacfox.meowclaw.scheduler;

import com.gacfox.meowclaw.dto.memory.MemoryConsolidationConfigDTO;
import com.gacfox.meowclaw.service.memory.MemoryConsolidationConfigService;
import com.gacfox.meowclaw.service.memory.MemoryConsolidationService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ScheduledFuture;

@Slf4j
@Component
public class MemoryConsolidationScheduler {
    private final ThreadPoolTaskScheduler taskScheduler;
    private final MemoryConsolidationConfigService configService;
    private final MemoryConsolidationService consolidationService;
    private ScheduledFuture<?> scheduledFuture;

    @Autowired
    public MemoryConsolidationScheduler(ThreadPoolTaskScheduler taskScheduler,
                                        MemoryConsolidationConfigService configService,
                                        MemoryConsolidationService consolidationService) {
        this.taskScheduler = taskScheduler;
        this.configService = configService;
        this.consolidationService = consolidationService;
    }

    @PostConstruct
    public void init() {
        refreshSchedule();
    }

    public synchronized void refreshSchedule() {
        MemoryConsolidationConfigDTO config = configService.getConfig();
        ScheduledFuture<?> nextFuture = createSchedule(config);
        ScheduledFuture<?> previousFuture = scheduledFuture;
        scheduledFuture = nextFuture;
        if (previousFuture != null) {
            previousFuture.cancel(false);
        }
        if (!config.isEnabled()) {
            log.info("离线记忆自动整理已关闭");
            return;
        }
        log.info("离线记忆自动整理已启用: type={}, cron={}, intervalMinutes={}",
                config.getTriggerType(), config.getCronExpression(), config.getIntervalMinutes());
    }

    private ScheduledFuture<?> createSchedule(MemoryConsolidationConfigDTO config) {
        if (!config.isEnabled()) {
            return null;
        }
        Runnable trigger = consolidationService::trigger;
        return switch (config.getTriggerType()) {
            case CRON -> taskScheduler.schedule(trigger, new CronTrigger(config.getCronExpression()));
            case FIXED_INTERVAL -> {
                Duration interval = Duration.ofMinutes(config.getIntervalMinutes());
                yield taskScheduler.scheduleWithFixedDelay(trigger, Instant.now().plus(interval), interval);
            }
            default -> throw new IllegalStateException("不支持的离线记忆整理触发方式");
        };
    }

    @PreDestroy
    public synchronized void cancelSchedule() {
        if (scheduledFuture != null) {
            scheduledFuture.cancel(false);
            scheduledFuture = null;
        }
    }
}
