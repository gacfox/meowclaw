package com.gacfox.meowclaw.service.notification;

import com.gacfox.meowclaw.converter.PlatformMessageConverter;
import com.gacfox.meowclaw.dto.common.Pagination;
import com.gacfox.meowclaw.dto.notification.PlatformMessageDTO;
import com.gacfox.meowclaw.dto.notification.PlatformMessageListItemDTO;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.entity.PlatformMessage;
import com.gacfox.meowclaw.repository.AgentRepository;
import com.gacfox.meowclaw.repository.PlatformMessageRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 单用户站内信服务。
 */
@Service
public class PlatformMessageService {
    private static final int TITLE_MAX_LENGTH = 200;
    private static final int CONTENT_MAX_LENGTH = 50000;
    private static final int BATCH_MAX_SIZE = 100;
    private static final Sort LIST_SORT = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final PlatformMessageRepository platformMessageRepository;
    private final AgentRepository agentRepository;
    private final PlatformMessageConverter platformMessageConverter;

    @Autowired
    public PlatformMessageService(PlatformMessageRepository platformMessageRepository,
                                  AgentRepository agentRepository,
                                  PlatformMessageConverter platformMessageConverter) {
        this.platformMessageRepository = platformMessageRepository;
        this.agentRepository = agentRepository;
        this.platformMessageConverter = platformMessageConverter;
    }

    /**
     * 以发件智能体当前名称创建站内信快照。
     *
     * @param agentId 发件智能体 ID
     * @param title   标题
     * @param content 完整正文
     * @return 已保存的站内信
     */
    @Transactional
    public PlatformMessageDTO send(Long agentId, String title, String content) {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("站内信标题不能为空");
        }
        String trimmedTitle = title.trim();
        if (trimmedTitle.length() > TITLE_MAX_LENGTH) {
            throw new IllegalArgumentException("站内信标题长度不能超过200");
        }
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("站内信正文不能为空");
        }
        if (content.length() > CONTENT_MAX_LENGTH) {
            throw new IllegalArgumentException("站内信正文长度不能超过50000");
        }
        if (agentId == null) {
            throw new IllegalArgumentException("发件智能体ID不能为空");
        }
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new IllegalArgumentException("发件智能体不存在"));

        PlatformMessage message = new PlatformMessage();
        message.setAgentId(agentId);
        message.setAgentName(agent.getName());
        message.setTitle(trimmedTitle);
        message.setContent(content);
        message.setRead(false);
        message.setCreatedAt(System.currentTimeMillis());
        return platformMessageConverter.toDTO(platformMessageRepository.save(message));
    }

    /**
     * 按组合条件查询站内信，页码从0开始。
     *
     * @param readStatus ALL、UNREAD 或 READ
     * @param agentId    发件智能体 ID，为空表示全部
     * @param keyword    标题或正文关键字
     * @param startTime  发送时间下限，包含边界
     * @param endTime    发送时间上限，包含边界
     * @param page       从0开始的页码
     * @param size       每页条数
     * @return 数据库分页结果
     */
    @Transactional(readOnly = true)
    public Pagination<PlatformMessageListItemDTO> list(String readStatus, Long agentId, String keyword,
                                                       Long startTime, Long endTime, int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("页码不能小于0");
        }
        if (size <= 0) {
            throw new IllegalArgumentException("每页条数必须大于0");
        }
        String status = readStatus == null ? "ALL" : readStatus;
        Boolean read = switch (status) {
            case "ALL" -> null;
            case "UNREAD" -> false;
            case "READ" -> true;
            default -> throw new IllegalArgumentException("非法读取状态: " + readStatus);
        };
        String queryKeyword = keyword == null || keyword.isBlank() ? null : "%" + keyword.trim() + "%";
        Pageable pageable = PageRequest.of(page, size, LIST_SORT);
        Page<PlatformMessage> result = platformMessageRepository.findMessages(
                read, agentId, queryKeyword, startTime, endTime, pageable);
        List<PlatformMessageListItemDTO> list = result.getContent().stream()
                .map(platformMessageConverter::toListItemDTO)
                .toList();
        return new Pagination<>(list, (int) result.getTotalElements(), result.getTotalPages(), page, size);
    }

    @Transactional(readOnly = true)
    public Long unreadCount() {
        return platformMessageRepository.countByReadFalse();
    }

    @Transactional(readOnly = true)
    public PlatformMessageDTO get(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("站内信ID不能为空");
        }
        PlatformMessage message = platformMessageRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("站内信不存在: " + id));
        return platformMessageConverter.toDTO(message);
    }

    /**
     * 批量标记已读，已读记录保持不变，首次阅读时间不会被覆盖。
     *
     * @param ids 站内信 ID 列表
     */
    @Transactional
    public void markRead(List<Long> ids) {
        List<PlatformMessage> messages = loadBatch(ids);
        long readAt = System.currentTimeMillis();
        List<PlatformMessage> unreadMessages = messages.stream()
                .filter(message -> !Boolean.TRUE.equals(message.getRead()))
                .toList();
        for (PlatformMessage message : unreadMessages) {
            message.setRead(true);
            message.setReadAt(readAt);
        }
        if (!unreadMessages.isEmpty()) {
            platformMessageRepository.saveAll(unreadMessages);
        }
    }

    /**
     * 将单条站内信标为未读并清空阅读时间。
     *
     * @param id 站内信 ID
     */
    @Transactional
    public void markUnread(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("站内信ID不能为空");
        }
        PlatformMessage message = platformMessageRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("站内信不存在: " + id));
        if (!Boolean.TRUE.equals(message.getRead()) && message.getReadAt() == null) {
            return;
        }
        message.setRead(false);
        message.setReadAt(null);
        platformMessageRepository.save(message);
    }

    /**
     * 批量物理删除站内信。
     *
     * @param ids 站内信 ID 列表
     */
    @Transactional
    public void delete(List<Long> ids) {
        platformMessageRepository.deleteAll(loadBatch(ids));
    }

    private List<PlatformMessage> loadBatch(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("站内信ID不能为空");
        }
        if (ids.size() > BATCH_MAX_SIZE) {
            throw new IllegalArgumentException("单次最多操作100条站内信");
        }
        if (ids.stream().anyMatch(id -> id == null)) {
            throw new IllegalArgumentException("站内信ID不能为空");
        }
        List<Long> distinctIds = new ArrayList<>(new LinkedHashSet<>(ids));
        List<PlatformMessage> messages = platformMessageRepository.findAllById(distinctIds);
        if (messages.size() != distinctIds.size()) {
            throw new IllegalArgumentException("部分站内信不存在");
        }
        return messages;
    }
}
