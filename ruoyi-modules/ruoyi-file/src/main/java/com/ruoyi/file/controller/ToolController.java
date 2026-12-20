package com.ruoyi.file.controller;

import com.ruoyi.common.core.domain.R;
import com.ruoyi.file.domain.dto.ToolRequest;
import com.ruoyi.file.domain.vo.ToolResult;
import com.ruoyi.file.service.IToolService;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.Status;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/tools")
public class ToolController
{
    private final IToolService toolService;
    private final HealthEndpoint healthEndpoint;

    public ToolController(IToolService toolService, HealthEndpoint healthEndpoint)
    {
        this.toolService = toolService;
        this.healthEndpoint = healthEndpoint;
    }

    @GetMapping("/health")
    public R<Map<String, String>> health()
    {
        // 匿名查询只返回整体可用性，不暴露 Redis、数据库等组件的连接信息。
        boolean ready = Status.UP.equals(healthEndpoint.health().getStatus());
        return R.ok(Map.of("status", ready ? "ok" : "unavailable"));
    }

    @GetMapping("/calendar/{year}/{month}")
    public R<ToolResult> calendar(@PathVariable int year, @PathVariable int month) throws Exception
    {
        return R.ok(toolService.calendar(year, month));
    }

    @PostMapping("/query")
    public R<ToolResult> query(@RequestBody ToolRequest request) throws Exception
    {
        return R.ok(toolService.query(request));
    }

    @PostMapping("/upload")
    public R<Map<String, String>> upload(@RequestHeader("Authorization") String token,
            @RequestPart("file") MultipartFile file, @RequestParam(defaultValue = "bin") String extension) throws Exception
    {
        return R.ok(Map.of("key", toolService.upload(token, file, extension)));
    }

    @PostMapping("/process")
    public R<ToolResult> process(@RequestHeader("Authorization") String token, @RequestBody ToolRequest request) throws Exception
    {
        return R.ok(toolService.process(token, request));
    }

    @GetMapping("/download/{key}")
    public void download(@RequestHeader("Authorization") String token, @PathVariable String key,
                         HttpServletResponse response) throws Exception
    {
        try (var result = toolService.download(token, key))
        {
            response.setContentType("application/octet-stream");
            response.setHeader("Content-Disposition", "attachment; filename=" + key);
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("Cache-Control", "private, no-store");
            response.setContentLengthLong(result.size());
            result.stream().transferTo(response.getOutputStream());
        }
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public R<?> invalid(IllegalArgumentException ex)
    {
        return R.fail(400, ex.getMessage());
    }

    @ExceptionHandler(SecurityException.class)
    public R<?> unauthorized(SecurityException ex)
    {
        return R.fail(401, ex.getMessage());
    }
}
