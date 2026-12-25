package com.ruoyi.file.domain.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ToolResult(List<String> days, String text, String name, Long size, String key, String image)
{
    public static ToolResult file(String name, long size, String key)
    {
        return new ToolResult(null, null, name, size, key, null);
    }

    public static ToolResult image(String name, long size, String image)
    {
        return new ToolResult(null, null, name, size, null, image);
    }
}
