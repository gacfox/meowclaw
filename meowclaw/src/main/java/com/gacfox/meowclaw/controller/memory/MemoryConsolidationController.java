package com.gacfox.meowclaw.controller.memory;

import com.gacfox.meowclaw.dto.common.ApiResult;
import com.gacfox.meowclaw.dto.memory.MemoryConsolidationConfigDTO;
import com.gacfox.meowclaw.dto.memory.MemoryConsolidationStatusDTO;
import com.gacfox.meowclaw.dto.memory.UpdateMemoryConsolidationConfigRequest;
import com.gacfox.meowclaw.scheduler.MemoryConsolidationScheduler;
import com.gacfox.meowclaw.service.memory.MemoryConsolidationConfigService;
import com.gacfox.meowclaw.service.memory.MemoryConsolidationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@Tag(name = "离线记忆整理")
@RestController
@RequestMapping("/api/memory-consolidation")
public class MemoryConsolidationController {
    private final MemoryConsolidationConfigService configService;
    private final MemoryConsolidationService consolidationService;
    private final MemoryConsolidationScheduler scheduler;

    @Autowired
    public MemoryConsolidationController(MemoryConsolidationConfigService configService,
                                         MemoryConsolidationService consolidationService,
                                         MemoryConsolidationScheduler scheduler) {
        this.configService = configService;
        this.consolidationService = consolidationService;
        this.scheduler = scheduler;
    }

    @Operation(summary = "查询离线记忆整理配置")
    @GetMapping("/config")
    public ApiResult<MemoryConsolidationConfigDTO> getConfig() {
        return ApiResult.success(configService.getConfig());
    }

    @Operation(summary = "更新离线记忆整理配置并重新注册调度")
    @PutMapping("/config")
    public ApiResult<MemoryConsolidationConfigDTO> updateConfig(
            @RequestBody @Valid UpdateMemoryConsolidationConfigRequest request) {
        MemoryConsolidationConfigDTO config = configService.updateConfig(request);
        scheduler.refreshSchedule();
        return ApiResult.success(config);
    }

    @Operation(summary = "异步立即整理一次，开关仅控制自动调度")
    @PostMapping("/trigger")
    public ApiResult<MemoryConsolidationStatusDTO> trigger() {
        boolean started = consolidationService.trigger();
        return ApiResult.success(started ? "离线记忆整理已开始" : "已有离线记忆整理任务正在运行",
                consolidationService.getStatus());
    }

    @Operation(summary = "查询当前或最近一次整理状态")
    @GetMapping("/status")
    public ApiResult<MemoryConsolidationStatusDTO> getStatus() {
        return ApiResult.success(consolidationService.getStatus());
    }
}
