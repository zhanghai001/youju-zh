package com.ruoyi.file.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import com.ruoyi.file.domain.FileUploadSession;
import com.ruoyi.file.domain.dto.ChunkUploadInitRequest;
import com.ruoyi.file.domain.dto.ChunkUploadStatus;
import com.ruoyi.system.api.domain.dto.FileQuery;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.ruoyi.common.core.domain.R;
import com.ruoyi.file.service.ISysFileService;
import com.ruoyi.common.security.annotation.RequiresLogin;
import com.ruoyi.system.api.domain.SysFile;

/**
 * 文件请求处理
 * 
 * @author ruoyi
 */
@RestController
public class SysFileController
{
    private static final Logger log = LoggerFactory.getLogger(SysFileController.class);

    @Autowired
    private ISysFileService sysFileService;

    /**
     * 文件上传请求
     */
    @PostMapping("upload")
    @RequiresLogin
    public R<SysFile> upload(@RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String primaryBiz,
            @RequestParam(required = false) String secondaryBiz,
            @RequestParam(required = false) String bizId)
    {
        try
        {
            // 上传并返回访问地址
            return R.ok(sysFileService.uploadFile(file, primaryBiz, secondaryBiz, bizId));
        }
        catch (Exception e)
        {
            log.error("上传文件失败", e);
            return R.fail(e.getMessage());
        }
    }

    /**
     * 文件删除请求
     */
    @DeleteMapping("delete")
    @RequiresLogin
    public R<Boolean> delete(String fileUrl)
    {
        try
        {
            sysFileService.deleteFileByUrl(fileUrl);
            return R.ok();
        }
        catch (Exception e)
        {
            log.error("删除文件失败", e);
            return R.fail(e.getMessage());
        }
    }

    @PostMapping("/chunk/init")
    @RequiresLogin
    public R<FileUploadSession> initChunkUpload(@Valid @RequestBody ChunkUploadInitRequest request)
    {
        try { return R.ok(sysFileService.initChunkUpload(request)); }
        catch (Exception e) { log.error("初始化分片上传失败", e); return R.fail(e.getMessage()); }
    }

    @PostMapping("/chunk/{uploadId}/{partNumber}")
    @RequiresLogin
    public R<Boolean> uploadChunk(@PathVariable String uploadId, @PathVariable int partNumber,
            @RequestPart("file") MultipartFile file)
    {
        try { sysFileService.uploadChunk(uploadId, partNumber, file); return R.ok(true); }
        catch (Exception e) { log.error("上传文件分片失败", e); return R.fail(e.getMessage()); }
    }

    @GetMapping("/chunk/{uploadId}")
    @RequiresLogin
    public R<ChunkUploadStatus> chunkStatus(@PathVariable String uploadId)
    {
        try { return R.ok(sysFileService.getChunkUploadStatus(uploadId)); }
        catch (Exception e) { return R.fail(e.getMessage()); }
    }

    @PostMapping("/chunk/{uploadId}/complete")
    @RequiresLogin
    public R<SysFile> completeChunkUpload(@PathVariable String uploadId)
    {
        try { return R.ok(sysFileService.completeChunkUpload(uploadId)); }
        catch (Exception e) { log.error("合并文件分片失败", e); return R.fail(e.getMessage()); }
    }

    @DeleteMapping("/chunk/{uploadId}")
    @RequiresLogin
    public R<Boolean> cancelChunkUpload(@PathVariable String uploadId)
    {
        try { sysFileService.cancelChunkUpload(uploadId); return R.ok(true); }
        catch (Exception e) { log.error("取消分片上传失败", e); return R.fail(e.getMessage()); }
    }

    @GetMapping("/info/{fileId}")
    @RequiresLogin
    public R<SysFile> getFile(@PathVariable Long fileId)
    {
        return R.ok(sysFileService.selectFileById(fileId));
    }

    @PostMapping("/list")
    @RequiresLogin
    public R<List<SysFile>> listFiles(@RequestBody FileQuery query)
    {
        return R.ok(sysFileService.selectFileList(query));
    }

    @GetMapping("/list/by-business")
    @RequiresLogin
    public R<List<SysFile>> listByBusiness(@RequestParam(required = false) String primaryBiz,
            @RequestParam(required = false) String secondaryBiz, @RequestParam(required = false) String bizId)
    {
        FileQuery query = new FileQuery();
        query.setPrimaryBiz(primaryBiz);
        query.setSecondaryBiz(secondaryBiz);
        query.setBizId(bizId);
        return R.ok(sysFileService.selectFileList(query));
    }

    @PostMapping("/list/by-ids")
    @RequiresLogin
    public R<List<SysFile>> listByIds(@RequestBody FileQuery query)
    {
        if (query.getFileIds() == null) return R.fail("fileIds is required");
        return R.ok(sysFileService.selectFileList(query));
    }

    @DeleteMapping("/{fileId}")
    @RequiresLogin
    public R<Boolean> deleteById(@PathVariable Long fileId)
    {
        try { sysFileService.deleteFile(fileId); return R.ok(true); }
        catch (Exception e) { log.error("删除文件失败", e); return R.fail(e.getMessage()); }
    }

    @GetMapping("/preview/{fileId}")
    @RequiresLogin
    public void preview(@PathVariable Long fileId, HttpServletResponse response) throws Exception
    {
        streamFile(fileId, response, false, false);
    }

    @GetMapping("/download/{fileId}")
    @RequiresLogin
    public void download(@PathVariable Long fileId, HttpServletResponse response) throws Exception
    {
        streamFile(fileId, response, true, false);
    }

    @GetMapping("/public/preview/{fileId}")
    public void publicPreview(@PathVariable Long fileId, HttpServletResponse response) throws Exception
    {
        streamFile(fileId, response, false, true);
    }

    @GetMapping("/public/download/{fileId}")
    public void publicDownload(@PathVariable Long fileId, HttpServletResponse response) throws Exception
    {
        streamFile(fileId, response, true, true);
    }

    @PostMapping("/download/zip")
    @RequiresLogin
    public void downloadZip(@RequestBody FileQuery query, HttpServletResponse response) throws Exception
    {
        if (query.getFileIds() == null || query.getFileIds().isEmpty())
            throw new IllegalArgumentException("fileIds is required");
        List<SysFile> files = sysFileService.selectFileList(query);
        response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename*=UTF-8''" + URLEncoder.encode("files.zip", StandardCharsets.UTF_8));
        byte[] buffer = new byte[8192];
        try (ZipOutputStream zip = new ZipOutputStream(response.getOutputStream(), StandardCharsets.UTF_8))
        {
            for (SysFile file : files)
            {
                zip.putNextEntry(new ZipEntry(zipEntryName(file)));
                try (InputStream input = sysFileService.openFile(file.getFileId()))
                {
                    int read;
                    while ((read = input.read(buffer)) != -1) zip.write(buffer, 0, read);
                }
                zip.closeEntry();
            }
        }
    }

    private void streamFile(Long fileId, HttpServletResponse response, boolean attachment, boolean anonymous) throws Exception
    {
        SysFile file = anonymous ? sysFileService.selectPublicFileById(fileId) : sysFileService.selectFileById(fileId);
        if (file == null) { response.sendError(HttpServletResponse.SC_NOT_FOUND); return; }
        response.setContentType(file.getContentType() == null ? MediaType.APPLICATION_OCTET_STREAM_VALUE : file.getContentType());
        if (attachment)
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''"
                    + URLEncoder.encode(file.getOriginalName(), StandardCharsets.UTF_8));
        else response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "inline; filename*=UTF-8''"
                + URLEncoder.encode(file.getOriginalName(), StandardCharsets.UTF_8));
        response.setContentLengthLong(file.getFileSize());
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Content-Security-Policy", "sandbox");
        response.setHeader("Cache-Control", "private, no-store");
        try (InputStream input = anonymous ? sysFileService.openPublicFile(fileId) : sysFileService.openFile(fileId))
        {
            input.transferTo(response.getOutputStream());
        }
    }

    private String zipEntryName(SysFile file)
    {
        return file.getFileId() + "_" + file.getOriginalName().replaceAll("[\\\\/:*?\"<>|]", "_");
    }
}
