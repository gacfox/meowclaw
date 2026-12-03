package com.gacfox.meowclaw.converter;

import com.gacfox.meowclaw.dto.chat.ChatEventDTO;
import com.gacfox.meowclaw.entity.ChatEvent;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface ChatEventConverter {
    @Mapping(target = "interjectionId", ignore = true)
    ChatEventDTO toDTO(ChatEvent entity);

    ChatEvent toEntity(ChatEventDTO dto);
}
