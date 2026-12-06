package com.ruoyi.file.service;

import com.ruoyi.file.mapper.FileUploadSessionMapper;
import com.ruoyi.file.mapper.SysFileMapper;
import com.ruoyi.system.api.domain.SysFile;
import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
public class FileUploadCleanup
{
    private static final Logger log = LoggerFactory.getLogger(FileUploadCleanup.class);
    private final FileUploadSessionMapper mapper;
    private final ISysFileService fileService;
    private final SysFileMapper fileMapper;
    private final MinioClient client;

    public FileUploadCleanup(FileUploadSessionMapper mapper, ISysFileService fileService, SysFileMapper fileMapper, MinioClient client)
    {
        this.mapper = mapper;
        this.fileService = fileService;
        this.fileMapper = fileMapper;
        this.client = client;
    }

    @Scheduled(fixedDelayString = "${file.cleanup-delay-ms:3600000}", initialDelay = 60000)
    public void cleanExpiredUploads()
    {
        for (SysFile file : fileMapper.selectPendingDeletes())
        {
            try
            {
                client.removeObject(RemoveObjectArgs.builder().bucket(file.getBucketName()).object(file.getObjectName()).build());
                fileMapper.markObjectDeleted(file.getFileId());
            }
            catch (Exception e) { log.error("Unable to remove deleted file {}", file.getFileId(), e); }
        }
        for (String uploadId : mapper.selectExpiredSessionIds())
        {
            try { fileService.cleanExpiredUpload(uploadId); }
            catch (Exception e) { log.error("Unable to clean expired upload {}", uploadId, e); }
        }
    }
}
