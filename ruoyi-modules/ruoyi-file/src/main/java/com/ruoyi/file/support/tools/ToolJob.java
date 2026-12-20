package com.ruoyi.file.support.tools;

import com.ruoyi.file.domain.dto.ToolRequest;
import com.ruoyi.file.domain.vo.ToolResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 工作目录和输入文件名由 ToolServiceImpl 生成，客户端只提供处理参数。 */
public record ToolJob(Path folder, ToolRequest request)
{
    public String action()
    {
        return request.action();
    }

    public List<Path> inputs()
    {
        return request.files().stream().map(folder::resolve).toList();
    }

    public Path first()
    {
        return folder.resolve(request.files().get(0));
    }

    public String value(String key)
    {
        return request.values().getOrDefault(key, "");
    }

    public String required(String key)
    {
        String value = value(key);
        if (value.isBlank()) throw new IllegalArgumentException("请填写完整的工具参数");
        return value;
    }

    public double number(String key, double fallback, double min, double max)
    {
        String raw = value(key);
        double number;
        try { number = raw.isBlank() ? fallback : Double.parseDouble(raw); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("请输入有效数字"); }
        if (!Double.isFinite(number) || number < min || number > max)
            throw new IllegalArgumentException("数值超出范围 " + min + " 到 " + max);
        return number;
    }

    public int integer(String key, int fallback, int min, int max)
    {
        return (int) number(key, fallback, min, max);
    }

    public static ToolResult output(Path file) throws IOException
    {
        return ToolResult.file(file.getFileName().toString(), Files.size(file), null);
    }

    public static ToolResult text(String value)
    {
        return new ToolResult(null, value, null, null, null, null);
    }

    public Path bundle(List<Path> files) throws IOException
    {
        if (files.isEmpty()) throw new IllegalArgumentException("所选范围没有可导出的内容");
        if (files.size() == 1) return files.get(0);
        Path zip = folder.resolve("results.zip");
        try (var stream = new ZipOutputStream(Files.newOutputStream(zip)))
        {
            for (Path path : files)
            {
                stream.putNextEntry(new ZipEntry(path.getFileName().toString()));
                Files.copy(path, stream);
                stream.closeEntry();
            }
        }
        return zip;
    }
}
