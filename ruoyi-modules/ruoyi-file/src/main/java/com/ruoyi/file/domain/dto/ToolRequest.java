package com.ruoyi.file.domain.dto;

import java.util.List;
import java.util.Map;

public record ToolRequest(String action, Map<String, String> values, List<String> files)
{
    public ToolRequest
    {
        values = values == null ? Map.of() : Map.copyOf(values);
        files = files == null ? List.of() : List.copyOf(files);
    }
}
