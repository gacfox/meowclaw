package com.gacfox.meowclaw.controller.a2a;

import com.gacfox.meowclaw.dto.a2a.A2AApiKeyDTO;
import com.gacfox.meowclaw.dto.a2a.A2AConfigDTO;
import com.gacfox.meowclaw.dto.a2a.UpdateA2AConfigRequest;
import com.gacfox.meowclaw.dto.common.ApiResult;
import com.gacfox.meowclaw.service.a2a.A2AConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "A2A 服务配置")
@RestController
@RequestMapping("/api/a2a")
public class A2AConfigController {
    private final A2AConfigService configService;

    @Autowired
    public A2AConfigController(A2AConfigService configService) {
        this.configService = configService;
    }

    @Operation(summary = "查询 A2A 服务配置")
    @GetMapping("/config")
    public ApiResult<A2AConfigDTO> getConfig() {
        return ApiResult.success(configService.getConfig());
    }

    @Operation(summary = "更新 A2A 开关与外部访问地址")
    @PutMapping("/config")
    public ApiResult<A2AConfigDTO> updateConfig(@RequestBody @Valid UpdateA2AConfigRequest request) {
        return ApiResult.success(configService.updateConfig(request));
    }

    @Operation(summary = "生成或重置全局 A2A API Key，完整 Key 仅本次返回")
    @PostMapping("/api-key")
    public ApiResult<A2AApiKeyDTO> generateApiKey() {
        return ApiResult.success(configService.generateApiKey());
    }

    @Operation(summary = "撤销 A2A API Key 并关闭服务")
    @DeleteMapping("/api-key")
    public ApiResult<A2AConfigDTO> revokeApiKey() {
        return ApiResult.success(configService.revokeApiKey());
    }
}
