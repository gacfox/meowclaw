package com.gacfox.meowclaw.dto.memory;

import com.gacfox.meowclaw.entity.MemoryNodeEntity;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class MemoryNodeEntityWithVectorDTO {
    private final MemoryNodeEntity relation;
    private final float[] descriptionVector;
}
