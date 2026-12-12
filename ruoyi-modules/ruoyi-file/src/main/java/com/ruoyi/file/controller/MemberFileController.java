package com.ruoyi.file.controller;

import com.ruoyi.common.core.domain.R;
import com.ruoyi.file.service.IMemberFileService;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/member")
public class MemberFileController
{
    private final IMemberFileService files;

    public MemberFileController(IMemberFileService files)
    {
        this.files = files;
    }

    @PostMapping("/upload")
    public R<Map<String, String>> upload(@RequestHeader("Authorization") String token,
            @RequestPart("file") MultipartFile file, @RequestParam(defaultValue="false") boolean avatar) throws Exception
    {
        try
        {
            var result = files.upload(token, file, avatar);
            return result == null ? R.fail(401, "请重新登录") : R.ok(result);
        }
        catch (IllegalArgumentException ex)
        {
            return R.fail(ex.getMessage());
        }
    }

    @GetMapping("/download/{fileId}")
    public void download(@RequestHeader("Authorization") String token, @PathVariable long fileId,
                         HttpServletResponse response) throws Exception
    {
        IMemberFileService.Download download;
        try { download = files.download(token, fileId); }
        catch (SecurityException | IllegalArgumentException e) { response.sendError(404); return; }
        if (download == null) { response.sendError(401); return; }
        try (var input = download.input())
        {
            response.setContentType("application/octet-stream");
            response.setHeader("Content-Disposition", "attachment; filename=" + fileId);
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("Cache-Control", "private, no-store");
            response.setContentLengthLong(download.size());
            input.transferTo(response.getOutputStream());
        }
    }
}
