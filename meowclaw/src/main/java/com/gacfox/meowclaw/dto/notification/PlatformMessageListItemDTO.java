package com.gacfox.meowclaw.dto.notification;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "站内信列表项")
public class PlatformMessageListItemDTO {
    @Schema(description = "站内信 ID")
    private Long id;
    @Schema(description = "发件智能体 ID")
    private Long agentId;
    @Schema(description = "发件智能体名称快照")
    private String agentName;
    @Schema(description = "标题")
    private String title;
    @Schema(description = "单行正文预览")
    private String contentPreview;
    @Schema(description = "是否已读")
    private Boolean read;
    @Schema(description = "首次阅读时间戳")
    private Long readAt;
    @Schema(description = "创建时间戳")
    private Long createdAt;
}
