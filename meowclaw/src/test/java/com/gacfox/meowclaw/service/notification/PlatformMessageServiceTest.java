package com.gacfox.meowclaw.service.notification;

import com.gacfox.meowclaw.converter.PlatformMessageConverterImpl;
import com.gacfox.meowclaw.dto.common.Pagination;
import com.gacfox.meowclaw.dto.notification.PlatformMessageDTO;
import com.gacfox.meowclaw.dto.notification.PlatformMessageListItemDTO;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.entity.PlatformMessage;
import com.gacfox.meowclaw.repository.AgentRepository;
import com.gacfox.meowclaw.repository.PlatformMessageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlatformMessageServiceTest {
    private PlatformMessageRepository messageRepository;
    private AgentRepository agentRepository;
    private PlatformMessageService service;

    @BeforeEach
    void setUp() {
        messageRepository = mock(PlatformMessageRepository.class);
        agentRepository = mock(AgentRepository.class);
        service = new PlatformMessageService(messageRepository, agentRepository, new PlatformMessageConverterImpl());
    }

    @Test
    void sendSnapshotsAgentNameAndPreservesContent() {
        Agent agent = new Agent();
        agent.setId(7L);
        agent.setName("发件智能体");
        when(agentRepository.findById(7L)).thenReturn(Optional.of(agent));
        when(messageRepository.save(any(PlatformMessage.class))).thenAnswer(invocation -> {
            PlatformMessage message = invocation.getArgument(0);
            message.setId(42L);
            return message;
        });
        String content = "  第一行\n第二行  ";

        PlatformMessageDTO result = service.send(7L, "  任务完成  ", content);

        ArgumentCaptor<PlatformMessage> captor = ArgumentCaptor.forClass(PlatformMessage.class);
        verify(messageRepository).save(captor.capture());
        PlatformMessage saved = captor.getValue();
        assertThat(saved.getAgentId()).isEqualTo(7L);
        assertThat(saved.getAgentName()).isEqualTo("发件智能体");
        assertThat(saved.getTitle()).isEqualTo("任务完成");
        assertThat(saved.getContent()).isEqualTo(content);
        assertThat(saved.getRead()).isFalse();
        assertThat(saved.getReadAt()).isNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(result.getId()).isEqualTo(42L);
        assertThat(result.getAgentName()).isEqualTo("发件智能体");
        assertThat(result.getContent()).isEqualTo(content);
    }

    @Test
    void sendValidatesInputAndSender() {
        assertThatThrownBy(() -> service.send(1L, " ", "正文")).hasMessageContaining("标题不能为空");
        assertThatThrownBy(() -> service.send(1L, "x".repeat(201), "正文")).hasMessageContaining("不能超过200");
        assertThatThrownBy(() -> service.send(1L, "标题", " \n\t")).hasMessageContaining("正文不能为空");
        assertThatThrownBy(() -> service.send(1L, "标题", "x".repeat(50001))).hasMessageContaining("不能超过50000");
        assertThatThrownBy(() -> service.send(null, "标题", "正文")).hasMessageContaining("智能体ID不能为空");
        when(agentRepository.findById(1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.send(1L, "标题", "正文")).hasMessageContaining("智能体不存在");
        verify(messageRepository, never()).save(any());
    }

    @Test
    void listUsesDatabasePaginationFiltersAndBuildsPreview() {
        PlatformMessage message = message(2L, false);
        message.setContent("  第一行 \n 第二行\t" + "x".repeat(205));
        Pageable requested = PageRequest.of(1, 1);
        when(messageRepository.findMessages(any(), any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(message), requested, 3));

        Pagination<PlatformMessageListItemDTO> result = service.list(
                "ALL", null, "  构建  ", 100L, 200L, 1, 1);

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(messageRepository).findMessages(
                isNull(), isNull(), eq("%构建%"), eq(100L), eq(200L), pageableCaptor.capture());
        Pageable pageable = pageableCaptor.getValue();
        assertThat(pageable.getPageNumber()).isEqualTo(1);
        assertThat(pageable.getPageSize()).isEqualTo(1);
        assertThat(pageable.getSort().getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(pageable.getSort().getOrderFor("id").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(result.getTotal()).isEqualTo(3);
        assertThat(result.getTotalPage()).isEqualTo(3);
        assertThat(result.getCurrent()).isEqualTo(1);
        assertThat(result.getList()).hasSize(1);
        assertThat(result.getList().get(0).getContentPreview())
                .startsWith("第一行 第二行")
                .hasSize(200);

        service.list("UNREAD", 7L, null, null, null, 0, 20);
        service.list("READ", null, " ", null, null, 0, 20);
        verify(messageRepository).findMessages(
                eq(false), eq(7L), isNull(), isNull(), isNull(), any(Pageable.class));
        verify(messageRepository).findMessages(
                eq(true), isNull(), isNull(), isNull(), isNull(), any(Pageable.class));
    }

    @Test
    void listRejectsInvalidPaginationAndReadStatus() {
        assertThatThrownBy(() -> service.list("ALL", null, null, null, null, -1, 20))
                .hasMessageContaining("页码");
        assertThatThrownBy(() -> service.list("ALL", null, null, null, null, 0, 0))
                .hasMessageContaining("每页条数");
        assertThatThrownBy(() -> service.list("UNKNOWN", null, null, null, null, 0, 20))
                .hasMessageContaining("非法读取状态");
    }

    @Test
    void unreadCountDelegatesToRepository() {
        when(messageRepository.countByReadFalse()).thenReturn(6L);

        assertThat(service.unreadCount()).isEqualTo(6L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void markReadOnlyUpdatesUnreadAndKeepsFirstReadAt() {
        PlatformMessage unread = message(1L, false);
        PlatformMessage alreadyRead = message(2L, true);
        alreadyRead.setReadAt(123L);
        when(messageRepository.findAllById(any())).thenReturn(List.of(unread, alreadyRead));

        service.markRead(List.of(1L, 2L, 1L));

        ArgumentCaptor<Iterable<PlatformMessage>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(messageRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).containsExactly(unread);
        assertThat(unread.getRead()).isTrue();
        assertThat(unread.getReadAt()).isNotNull();
        assertThat(alreadyRead.getReadAt()).isEqualTo(123L);

        when(messageRepository.findAllById(any())).thenReturn(List.of(alreadyRead));
        service.markRead(List.of(2L));
        verify(messageRepository, times(1)).saveAll(any());
    }

    @Test
    void batchOperationsRejectInvalidOrMissingIds() {
        assertThatThrownBy(() -> service.markRead(null)).hasMessageContaining("ID不能为空");
        assertThatThrownBy(() -> service.delete(List.of())).hasMessageContaining("ID不能为空");
        assertThatThrownBy(() -> service.delete(Stream.generate(() -> 1L).limit(101).toList()))
                .hasMessageContaining("最多操作100条");
        assertThatThrownBy(() -> service.markRead(Arrays.asList((Long) null))).hasMessageContaining("ID不能为空");
        verify(messageRepository, never()).findAllById(any());

        when(messageRepository.findAllById(any())).thenReturn(List.of(message(1L, false)));
        assertThatThrownBy(() -> service.markRead(List.of(1L, 99L))).hasMessageContaining("不存在");
        assertThatThrownBy(() -> service.delete(List.of(1L, 99L))).hasMessageContaining("不存在");
        verify(messageRepository, never()).deleteAll(any());
    }

    @Test
    void markUnreadClearsReadStateAndReadAt() {
        PlatformMessage message = message(1L, true);
        message.setReadAt(123L);
        when(messageRepository.findById(1L)).thenReturn(Optional.of(message));

        service.markUnread(1L);

        assertThat(message.getRead()).isFalse();
        assertThat(message.getReadAt()).isNull();
        verify(messageRepository).save(message);

        when(messageRepository.findAllById(any())).thenReturn(List.of(message));
        service.markRead(List.of(1L));
        assertThat(message.getRead()).isTrue();
        assertThat(message.getReadAt()).isNotNull();
    }

    @Test
    void markUnreadIsIdempotentAndRejectsMissingMessage() {
        PlatformMessage unread = message(1L, false);
        when(messageRepository.findById(1L)).thenReturn(Optional.of(unread));
        when(messageRepository.findById(99L)).thenReturn(Optional.empty());

        service.markUnread(1L);

        verify(messageRepository, never()).save(any());
        assertThatThrownBy(() -> service.markUnread(99L)).hasMessageContaining("站内信不存在");
        assertThatThrownBy(() -> service.markUnread(null)).hasMessageContaining("ID不能为空");
    }

    @Test
    void deletePhysicallyDeletesEveryRequestedMessage() {
        List<PlatformMessage> messages = new ArrayList<>(List.of(message(1L, false), message(2L, true)));
        when(messageRepository.findAllById(any())).thenReturn(messages);

        service.delete(List.of(1L, 2L));

        verify(messageRepository).deleteAll(messages);
    }

    @Test
    void getReturnsFullContentAndRejectsMissingMessage() {
        PlatformMessage message = message(9L, false);
        message.setContent("完整正文\n第二行");
        when(messageRepository.findById(9L)).thenReturn(Optional.of(message));
        when(messageRepository.findById(99L)).thenReturn(Optional.empty());

        PlatformMessageDTO result = service.get(9L);

        assertThat(result.getContent()).isEqualTo("完整正文\n第二行");
        assertThatThrownBy(() -> service.get(99L)).hasMessageContaining("站内信不存在");
        assertThatThrownBy(() -> service.get(null)).hasMessageContaining("ID不能为空");
    }

    private PlatformMessage message(Long id, boolean read) {
        PlatformMessage message = new PlatformMessage();
        message.setId(id);
        message.setAgentId(7L);
        message.setAgentName("智能体");
        message.setTitle("标题");
        message.setContent("正文");
        message.setRead(read);
        message.setCreatedAt(1000L);
        return message;
    }
}
