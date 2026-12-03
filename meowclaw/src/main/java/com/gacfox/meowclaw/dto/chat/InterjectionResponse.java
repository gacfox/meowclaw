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
@Schema(description = "插嘴受理结果")
public class InterjectionResponse {
    @Schema(description = "插嘴 ID")
    private String interjectionId;
}
