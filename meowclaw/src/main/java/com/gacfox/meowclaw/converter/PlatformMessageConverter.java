package com.gacfox.meowclaw.converter;

import com.gacfox.meowclaw.dto.notification.PlatformMessageDTO;
import com.gacfox.meowclaw.dto.notification.PlatformMessageListItemDTO;
import com.gacfox.meowclaw.entity.PlatformMessage;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

@Mapper(componentModel = "spring")
public interface PlatformMessageConverter {
    int PREVIEW_MAX_LENGTH = 200;

    PlatformMessageDTO toDTO(PlatformMessage entity);

    @Mapping(target = "contentPreview", source = "content", qualifiedByName = "contentPreview")
    PlatformMessageListItemDTO toListItemDTO(PlatformMessage entity);

    /**
     * 将正文压缩为最多200字符的单行预览。
     *
     * @param content 完整正文
     * @return 单行正文预览
     */
    @Named("contentPreview")
    default String toContentPreview(String content) {
        if (content == null) {
            return null;
        }
        String preview = content.strip().replaceAll("\\s+", " ");
        return preview.length() <= PREVIEW_MAX_LENGTH ? preview : preview.substring(0, PREVIEW_MAX_LENGTH);
    }
}
