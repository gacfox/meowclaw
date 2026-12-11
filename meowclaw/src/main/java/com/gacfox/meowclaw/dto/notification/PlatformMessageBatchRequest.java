package com.gacfox.meowclaw.dto.notification;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "站内信批量操作请求")
public class PlatformMessageBatchRequest {
    @NotEmpty(message = "站内信ID不能为空")
    @Size(max = 100, message = "单次最多操作100条站内信")
    @Schema(description = "站内信 ID 列表，最多100条")
    private List<@NotNull(message = "站内信ID不能为空") Long> ids;
}
