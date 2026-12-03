package com.gacfox.meowclaw.dto.workspace;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@Getter
@AllArgsConstructor
public class WorkspaceDownloadDTO {
    private final String filename;
    private final Long contentLength;
    private final StreamingResponseBody body;
}
