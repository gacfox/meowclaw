package com.gacfox.meowclaw.controller.notification;

import com.gacfox.meowclaw.dto.common.ApiResult;
import com.gacfox.meowclaw.dto.common.Pagination;
import com.gacfox.meowclaw.dto.notification.PlatformMessageBatchRequest;
import com.gacfox.meowclaw.dto.notification.PlatformMessageDTO;
import com.gacfox.meowclaw.dto.notification.PlatformMessageListItemDTO;
import com.gacfox.meowclaw.service.notification.PlatformMessageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * 站内信管理。
 */
@Tag(name = "站内信")
@RestController
@RequestMapping("/api/platform-message")
public class PlatformMessageController {
    private final PlatformMessageService platformMessageService;

    @Autowired
    public PlatformMessageController(PlatformMessageService platformMessageService) {
        this.platformMessageService = platformMessageService;
    }

    @Operation(summary = "分页查询站内信")
    @GetMapping
    public ApiResult<Pagination<PlatformMessageListItemDTO>> list(
            @Parameter(description = "读取状态：ALL、UNREAD、READ") @RequestParam(defaultValue = "ALL") String readStatus,
            @Parameter(description = "发件智能体 ID") @RequestParam(required = false) Long agentId,
            @Parameter(description = "标题或正文关键字") @RequestParam(required = false) String keyword,
            @Parameter(description = "发送时间下限，包含边界") @RequestParam(required = false) Long startTime,
            @Parameter(description = "发送时间上限，包含边界") @RequestParam(required = false) Long endTime,
            @Parameter(description = "页码，从 0 开始") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "每页条数") @RequestParam(defaultValue = "20") int size) {
        return ApiResult.success(platformMessageService.list(
                readStatus, agentId, keyword, startTime, endTime, page, size));
    }

    @Operation(summary = "查询未读站内信数量")
    @GetMapping("/unread-count")
    public ApiResult<Long> unreadCount() {
        return ApiResult.success(platformMessageService.unreadCount());
    }

    @Operation(summary = "查询站内信完整正文")
    @GetMapping("/{id}")
    public ApiResult<PlatformMessageDTO> get(@Parameter(description = "站内信 ID") @PathVariable Long id) {
        return ApiResult.success(platformMessageService.get(id));
    }

    @Operation(summary = "批量标记站内信已读")
    @PutMapping("/read")
    public ApiResult<Void> markRead(@RequestBody @Valid PlatformMessageBatchRequest request) {
        platformMessageService.markRead(request.getIds());
        return ApiResult.success((Void) null);
    }

    @Operation(summary = "将单条站内信标为未读")
    @PutMapping("/{id}/unread")
    public ApiResult<Void> markUnread(@Parameter(description = "站内信 ID") @PathVariable Long id) {
        platformMessageService.markUnread(id);
        return ApiResult.success((Void) null);
    }

    @Operation(summary = "批量物理删除站内信")
    @DeleteMapping
    public ApiResult<Void> delete(@RequestBody @Valid PlatformMessageBatchRequest request) {
        platformMessageService.delete(request.getIds());
        return ApiResult.success((Void) null);
    }
}
