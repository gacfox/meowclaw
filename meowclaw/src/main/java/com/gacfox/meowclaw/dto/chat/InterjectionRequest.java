package com.gacfox.meowclaw.dto.chat;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "运行中插嘴请求")
public class InterjectionRequest {
    @Schema(description = "文本内容")
    private String content;
}
