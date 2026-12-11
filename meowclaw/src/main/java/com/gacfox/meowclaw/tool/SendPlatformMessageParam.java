package com.gacfox.meowclaw.tool;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.gacfox.proarc.agentic.tool.AgenticToolParam;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class SendPlatformMessageParam {
    @JsonProperty("title")
    @AgenticToolParam(name = "title", description = "站内信标题，最多200字符")
    private String title;

    @JsonProperty("content")
    @AgenticToolParam(name = "content", description = "站内信完整正文，最多50000字符")
    private String content;
}
