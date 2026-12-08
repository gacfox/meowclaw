package com.gacfox.meowclaw.dto.a2a;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "新生成的 A2A API Key，完整 Key 仅返回一次")
public class A2AApiKeyDTO {
    private String apiKey;
    private String prefix;
    private Long createdAt;
}
