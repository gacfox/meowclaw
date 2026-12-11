package com.gacfox.meowclaw.repository;

import com.gacfox.meowclaw.entity.PlatformMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class PlatformMessageRepositoryTest {
    private static final Sort LIST_SORT = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    @Autowired
    private PlatformMessageRepository repository;

    @Test
    void schemaSupportsSortedPagingAndCombinedFilters() {
        PlatformMessage older = message("较早", 1L, false, 100L);
        PlatformMessage unread = message("同时间未读", 1L, false, 200L);
        unread.setContent("构建失败详情");
        PlatformMessage read = message("构建报告", 2L, true, 200L);
        repository.saveAllAndFlush(List.of(older, unread, read));

        List<PlatformMessage> all = repository.findMessages(
                null, null, null, null, null, PageRequest.of(0, 2, LIST_SORT)).getContent();
        List<PlatformMessage> unreadPage = repository.findMessages(
                false, null, null, null, null, PageRequest.of(0, 20, LIST_SORT)).getContent();
        List<PlatformMessage> contentKeyword = repository.findMessages(
                false, 1L, "%构建%", 150L, 200L, PageRequest.of(0, 20, LIST_SORT)).getContent();
        List<PlatformMessage> titleKeyword = repository.findMessages(
                null, 2L, "%构建%", null, null, PageRequest.of(0, 20, LIST_SORT)).getContent();
        List<PlatformMessage> inclusiveTime = repository.findMessages(
                null, null, null, 100L, 100L, PageRequest.of(0, 20, LIST_SORT)).getContent();

        assertThat(all).extracting(PlatformMessage::getId).containsExactly(read.getId(), unread.getId());
        assertThat(unreadPage).extracting(PlatformMessage::getId).containsExactly(unread.getId(), older.getId());
        assertThat(contentKeyword).extracting(PlatformMessage::getId).containsExactly(unread.getId());
        assertThat(titleKeyword).extracting(PlatformMessage::getId).containsExactly(read.getId());
        assertThat(inclusiveTime).extracting(PlatformMessage::getId).containsExactly(older.getId());
        assertThat(repository.countByReadFalse()).isEqualTo(2);
    }

    private PlatformMessage message(String title, Long agentId, boolean read, long createdAt) {
        PlatformMessage message = new PlatformMessage();
        message.setAgentId(agentId);
        message.setAgentName("智能体");
        message.setTitle(title);
        message.setContent("正文");
        message.setRead(read);
        message.setReadAt(read ? createdAt : null);
        message.setCreatedAt(createdAt);
        return message;
    }
}
