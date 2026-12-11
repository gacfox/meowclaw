package com.gacfox.meowclaw.controller.notification;

import com.gacfox.meowclaw.dto.common.Pagination;
import com.gacfox.meowclaw.dto.notification.PlatformMessageDTO;
import com.gacfox.meowclaw.dto.notification.PlatformMessageListItemDTO;
import com.gacfox.meowclaw.exception.GlobalExceptionHandler;
import com.gacfox.meowclaw.service.notification.PlatformMessageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class PlatformMessageControllerTest {
    private PlatformMessageService messageService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        messageService = mock(PlatformMessageService.class);
        mockMvc = standaloneSetup(new PlatformMessageController(messageService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void listsMessagesWithZeroBasedPagination() throws Exception {
        PlatformMessageListItemDTO item = new PlatformMessageListItemDTO(
                1L, 7L, "智能体", "标题", "正文预览", false, null, 1000L);
        when(messageService.list("UNREAD", 7L, "构建", 100L, 200L, 0, 20))
                .thenReturn(new Pagination<>(List.of(item), 1, 1, 0, 20));

        mockMvc.perform(get("/api/platform-message")
                        .param("readStatus", "UNREAD")
                        .param("agentId", "7")
                        .param("keyword", "构建")
                        .param("startTime", "100")
                        .param("endTime", "200")
                        .param("page", "0").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.current").value(0))
                .andExpect(jsonPath("$.data.list[0].contentPreview").value("正文预览"))
                .andExpect(jsonPath("$.data.list[0].content").doesNotExist());
    }

    @Test
    void returnsUnreadCount() throws Exception {
        when(messageService.unreadCount()).thenReturn(5L);

        mockMvc.perform(get("/api/platform-message/unread-count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(5));
    }

    @Test
    void returnsFullMessageDetail() throws Exception {
        PlatformMessageDTO message = new PlatformMessageDTO(
                1L, 7L, "智能体", "标题", "完整正文\n第二行", false, null, 1000L);
        when(messageService.get(1L)).thenReturn(message);

        mockMvc.perform(get("/api/platform-message/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("完整正文\n第二行"));
    }

    @Test
    void marksBatchAsRead() throws Exception {
        mockMvc.perform(put("/api/platform-message/read")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[1,2]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(messageService).markRead(List.of(1L, 2L));
    }

    @Test
    void marksSingleMessageAsUnread() throws Exception {
        mockMvc.perform(put("/api/platform-message/1/unread"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"));

        verify(messageService).markUnread(1L);
    }

    @Test
    void deletesBatch() throws Exception {
        mockMvc.perform(delete("/api/platform-message")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[1,2]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"));

        verify(messageService).delete(List.of(1L, 2L));
    }

    @Test
    void rejectsEmptyBatch() throws Exception {
        mockMvc.perform(put("/api/platform-message/read")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1"));

        verify(messageService, never()).markRead(any());
    }
}
