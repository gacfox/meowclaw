package com.gacfox.meowclaw.dto.a2a;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Schema(description = "更新 A2A 服务配置")
public class UpdateA2AConfigRequest {
    @NotNull(message = "enabled 不能为空")
    private Boolean enabled;

    @NotBlank(message = "外部访问地址不能为空")
    private String publicBaseUrl;
}
