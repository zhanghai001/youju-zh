package com.ruoyi.file.service;

import com.ruoyi.common.core.utils.StringUtils;
import com.ruoyi.common.core.utils.uuid.IdUtils;
import com.ruoyi.common.security.utils.SecurityUtils;
import com.ruoyi.file.config.MinioConfig;
import com.ruoyi.file.domain.FileUploadPart;
import com.ruoyi.file.domain.FileUploadSession;
import com.ruoyi.file.domain.dto.ChunkUploadInitRequest;
import com.ruoyi.file.domain.dto.ChunkUploadStatus;
import com.ruoyi.system.api.domain.dto.FileQuery;
import com.ruoyi.file.mapper.FileUploadPartMapper;
import com.ruoyi.file.mapper.FileUploadSessionMapper;
import com.ruoyi.file.mapper.SysFileMapper;
import com.ruoyi.system.api.domain.SysFile;
import com.ruoyi.system.api.enums.FilePrimaryBusiness;
import com.ruoyi.system.api.enums.FileSecondaryBusiness;
import io.minio.BucketExistsArgs;
import io.minio.ComposeObjectArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.SourceObject;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.apache.commons.io.FilenameUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.multipart.MultipartFile;

@Service
public class MinioSysFileServiceImpl implements ISysFileService
{
    private static final Logger log = LoggerFactory.getLogger(MinioSysFileServiceImpl.class);
    private static final long MIN_CHUNK_SIZE = 5 * 1024 * 1024L;
    private static final long DEFAULT_CHUNK_SIZE = 10 * 1024 * 1024L;
    private static final int MAX_PARTS = 10000;

    private final MinioConfig minioConfig;
    private final MinioClient client;
    private final SysFileMapper fileMapper;
    private final FileUploadSessionMapper sessionMapper;
    private final FileUploadPartMapper partMapper;

    @Value("${file.domain:http://127.0.0.1:9300}")
    private String fileDomain;

    @Value("${file.max-size:10737418240}")
    private long maxSize;

    public MinioSysFileServiceImpl(MinioConfig minioConfig, MinioClient client, SysFileMapper fileMapper,
            FileUploadSessionMapper sessionMapper, FileUploadPartMapper partMapper)
    {
        this.minioConfig = minioConfig;
        this.client = client;
        this.fileMapper = fileMapper;
        this.sessionMapper = sessionMapper;
        this.partMapper = partMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SysFile uploadFile(MultipartFile file, String primaryBiz, String secondaryBiz, String bizId) throws Exception
    {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("file must not be empty");
        validateSize(file.getSize());
        validateBizId(bizId);
        validateBusiness(primaryBiz, secondaryBiz);
        ensureBucket();

        String originalName = safeOriginalName(file.getOriginalFilename());
        String objectName = buildObjectName(originalName);
        deleteOnRollback(minioConfig.getBucketName(), objectName);
        String contentType = StringUtils.isEmpty(file.getContentType()) ? "application/octet-stream" : file.getContentType();
        String etag;
        try (InputStream input = file.getInputStream())
        {
            etag = client.putObject(PutObjectArgs.builder().bucket(minioConfig.getBucketName()).object(objectName)
                    .stream(input, file.getSize(), -1L).contentType(contentType).build()).etag();
        }

        SysFile metadata = new SysFile();
        metadata.setPrimaryBiz(FilePrimaryBusiness.fromCode(primaryBiz).getCode());
        metadata.setSecondaryBiz(FileSecondaryBusiness.fromCode(secondaryBiz).getCode());
        metadata.setBizId(bizId);
        metadata.setOriginalName(originalName);
        metadata.setFileName(FilenameUtils.getName(objectName));
        metadata.setBucketName(minioConfig.getBucketName());
        metadata.setObjectName(objectName);
        metadata.setFileSize(file.getSize());
        metadata.setFileSuffix(extension(originalName));
        metadata.setContentType(contentType);
        metadata.setEtag(etag);
        metadata.setStorageType("MINIO");
        metadata.setUploadType("NORMAL");
        metadata.setStatus("0");
        metadata.setDelFlag("0");
        metadata.setCreateBy(currentUser());
        fileMapper.insertFile(metadata);
        setAccessUrls(metadata);
        fileMapper.updateFileUrls(metadata);
        return metadata;
    }

    @Override
    public SysFile selectFileById(Long fileId)
    {
        SysFile file = fileMapper.selectFileById(fileId);
        checkFileOwner(file);
        return file;
    }

    @Override
    public List<SysFile> selectFileList(FileQuery query)
    {
        if (query != null && query.getFileIds() != null && query.getFileIds().size() > 200)
            throw new IllegalArgumentException("at most 200 file IDs are allowed");
        FileQuery effective = query == null ? new FileQuery() : query;
        if (StringUtils.isNotEmpty(effective.getPrimaryBiz()))
            effective.setPrimaryBiz(FilePrimaryBusiness.fromCode(effective.getPrimaryBiz()).getCode());
        if (StringUtils.isNotEmpty(effective.getSecondaryBiz()))
            effective.setSecondaryBiz(FileSecondaryBusiness.fromCode(effective.getSecondaryBiz()).getCode());
        effective.setCreateBy(SecurityUtils.isAdmin() ? null : currentUser());
        return fileMapper.selectFileList(effective);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteFile(Long fileId) throws Exception
    {
        SysFile metadata = fileMapper.selectFileById(fileId);
        if (metadata == null) throw new IllegalArgumentException("file not found: " + fileId);
        checkFileOwner(metadata);
        fileMapper.deleteFileById(fileId);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization()
        {
            @Override
            public void afterCommit() { removeQuietly(metadata.getBucketName(), metadata.getObjectName()); }
        });
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteFileByUrl(String fileUrl) throws Exception
    {
        if (StringUtils.isEmpty(fileUrl)) return;
        SysFile file = fileMapper.selectFileByUrl(fileUrl);
        if (file == null) throw new IllegalArgumentException("file not found by url");
        deleteFile(file.getFileId());
    }

    @Override
    public InputStream openFile(Long fileId) throws Exception
    {
        SysFile metadata = fileMapper.selectFileById(fileId);
        if (metadata == null) throw new IllegalArgumentException("file not found: " + fileId);
        checkFileOwner(metadata);
        return client.getObject(GetObjectArgs.builder().bucket(metadata.getBucketName()).object(metadata.getObjectName()).build());
    }

    @Override
    public SysFile selectPublicFileById(Long fileId)
    {
        SysFile file = fileMapper.selectFileById(fileId);
        // Never expose private files through the anonymous route, even to administrators.
        return file != null && FileSecondaryBusiness.allowsAnonymousRead(file.getPrimaryBiz(), file.getSecondaryBiz())
                ? file : null;
    }

    @Override
    public InputStream openPublicFile(Long fileId) throws Exception
    {
        SysFile file = selectPublicFileById(fileId);
        if (file == null) throw new IllegalArgumentException("public file not found");
        return client.getObject(GetObjectArgs.builder().bucket(file.getBucketName()).object(file.getObjectName()).build());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FileUploadSession initChunkUpload(ChunkUploadInitRequest request) throws Exception
    {
        validateBusiness(request.getPrimaryBiz(), request.getSecondaryBiz());
        if (request.getFileSize() == null) throw new IllegalArgumentException("fileSize is required");
        validateSize(request.getFileSize());
        validateBizId(request.getBizId());
        long chunkSize = request.getChunkSize() == null ? DEFAULT_CHUNK_SIZE : request.getChunkSize();
        if (chunkSize < MIN_CHUNK_SIZE || chunkSize > 100 * 1024 * 1024L)
            throw new IllegalArgumentException("chunkSize must be between 5 and 100 MiB");
        int totalChunks = (int) ((request.getFileSize() + chunkSize - 1) / chunkSize);
        if (totalChunks > MAX_PARTS) throw new IllegalArgumentException("too many chunks");
        ensureBucket();

        String originalName = safeOriginalName(request.getFileName());
        FileUploadSession session = new FileUploadSession();
        session.setUploadId(IdUtils.fastSimpleUUID());
        session.setPrimaryBiz(FilePrimaryBusiness.fromCode(request.getPrimaryBiz()).getCode());
        session.setSecondaryBiz(FileSecondaryBusiness.fromCode(request.getSecondaryBiz()).getCode());
        session.setBizId(request.getBizId());
        session.setOriginalName(originalName);
        session.setBucketName(minioConfig.getBucketName());
        session.setObjectName(buildObjectName(originalName));
        session.setFileSize(request.getFileSize());
        session.setFileSuffix(extension(originalName));
        session.setContentType(StringUtils.isEmpty(request.getContentType()) ? "application/octet-stream" : request.getContentType());
        session.setFileHash(request.getFileHash());
        session.setChunkSize(chunkSize);
        session.setTotalChunks(totalChunks);
        session.setUploadedChunks(0);
        session.setUploadedSize(0L);
        session.setStatus("UPLOADING");
        session.setCreateBy(currentUser());
        session.setExpireTime(Date.from(java.time.Instant.now().plus(Duration.ofDays(1))));
        sessionMapper.insertSession(session);
        return session;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void uploadChunk(String uploadId, int partNumber, MultipartFile file) throws Exception
    {
        FileUploadSession session = lockActiveSession(uploadId);
        if (partNumber < 1 || partNumber > session.getTotalChunks()) throw new IllegalArgumentException("invalid part number");
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("chunk must not be empty");
        if (partNumber < session.getTotalChunks() && file.getSize() != session.getChunkSize())
            throw new IllegalArgumentException("non-final chunk size must equal chunkSize");
        if (partNumber == session.getTotalChunks() && file.getSize() > session.getChunkSize())
            throw new IllegalArgumentException("final chunk is too large");
        long expectedSize = partNumber == session.getTotalChunks()
                ? session.getFileSize() - (session.getTotalChunks() - 1L) * session.getChunkSize() : session.getChunkSize();
        if (file.getSize() != expectedSize) throw new IllegalArgumentException("chunk size does not match expected size");

        FileUploadPart previous = partMapper.selectPart(uploadId, partNumber);
        String partObject = "multipart/" + uploadId + "/" + partNumber + "-" + UUID.randomUUID();
        deleteOnRollback(session.getBucketName(), partObject);
        String etag;
        try (InputStream input = file.getInputStream())
        {
            etag = client.putObject(PutObjectArgs.builder().bucket(session.getBucketName()).object(partObject)
                    .stream(input, file.getSize(), -1L).contentType(session.getContentType()).build()).etag();
        }
        FileUploadPart part = new FileUploadPart();
        part.setUploadId(uploadId);
        part.setPartNumber(partNumber);
        part.setObjectName(partObject);
        part.setPartSize(file.getSize());
        part.setEtag(etag);
        partMapper.upsertPart(part);
        refreshSessionState(session);
        if (previous != null)
        {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization()
            {
                @Override
                public void afterCommit() { removeQuietly(session.getBucketName(), previous.getObjectName()); }
            });
        }
    }

    @Override
    public ChunkUploadStatus getChunkUploadStatus(String uploadId)
    {
        FileUploadSession session = requireSession(uploadId);
        List<FileUploadPart> parts = partMapper.selectParts(uploadId);
        ChunkUploadStatus status = new ChunkUploadStatus();
        status.setUploadId(uploadId);
        status.setChunkSize(session.getChunkSize());
        status.setTotalChunks(session.getTotalChunks());
        status.setUploadedParts(parts.stream().map(FileUploadPart::getPartNumber).toList());
        status.setUploadedSize(parts.stream().mapToLong(FileUploadPart::getPartSize).sum());
        status.setStatus(session.getStatus());
        status.setFileId(session.getFileId());
        return status;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SysFile completeChunkUpload(String uploadId) throws Exception
    {
        FileUploadSession session = sessionMapper.lockSessionById(uploadId);
        checkSession(session);
        if ("COMPLETED".equals(session.getStatus())) return selectFileById(session.getFileId());
        checkExpiry(session);
        List<FileUploadPart> parts = partMapper.selectParts(uploadId);
        if (parts.size() != session.getTotalChunks()) throw new IllegalStateException("some chunks are missing");
        long uploadedSize = parts.stream().mapToLong(FileUploadPart::getPartSize).sum();
        if (uploadedSize != session.getFileSize()) throw new IllegalStateException("uploaded size does not match file size");

        List<SourceObject> sources = new ArrayList<>();
        for (FileUploadPart part : parts)
        {
            sources.add(SourceObject.builder().bucket(session.getBucketName()).object(part.getObjectName()).build());
        }
        deleteOnRollback(session.getBucketName(), session.getObjectName());
        String etag = client.composeObject(ComposeObjectArgs.builder().bucket(session.getBucketName()).object(session.getObjectName())
                .sources(sources).build()).etag();

        SysFile metadata = new SysFile();
        metadata.setPrimaryBiz(session.getPrimaryBiz());
        metadata.setSecondaryBiz(session.getSecondaryBiz());
        metadata.setBizId(session.getBizId());
        metadata.setOriginalName(session.getOriginalName());
        metadata.setFileName(FilenameUtils.getName(session.getObjectName()));
        metadata.setBucketName(session.getBucketName());
        metadata.setObjectName(session.getObjectName());
        metadata.setFileSize(session.getFileSize());
        metadata.setFileSuffix(session.getFileSuffix());
        metadata.setContentType(session.getContentType());
        metadata.setEtag(etag);
        metadata.setFileHash(session.getFileHash());
        metadata.setStorageType("MINIO");
        metadata.setUploadType("CHUNKED");
        metadata.setStatus("0");
        metadata.setDelFlag("0");
        metadata.setCreateBy(session.getCreateBy());
        fileMapper.insertFile(metadata);
        setAccessUrls(metadata);
        fileMapper.updateFileUrls(metadata);
        session.setFileId(metadata.getFileId());
        sessionMapper.finishSession(session);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization()
        {
            @Override
            public void afterCommit()
            {
                for (FileUploadPart part : parts) removeQuietly(session.getBucketName(), part.getObjectName());
            }
        });
        return metadata;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelChunkUpload(String uploadId) throws Exception
    {
        FileUploadSession session = sessionMapper.lockSessionById(uploadId);
        checkSession(session);
        if ("COMPLETED".equals(session.getStatus())) throw new IllegalStateException("upload is already completed");
        for (FileUploadPart part : partMapper.selectParts(uploadId))
            client.removeObject(RemoveObjectArgs.builder().bucket(session.getBucketName()).object(part.getObjectName()).build());
        partMapper.deleteParts(uploadId);
        sessionMapper.deleteSession(uploadId);
    }

    private FileUploadSession requireSession(String uploadId)
    {
        FileUploadSession session = sessionMapper.selectSessionById(uploadId);
        checkSession(session);
        checkExpiry(session);
        return session;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cleanExpiredUpload(String uploadId) throws Exception
    {
        FileUploadSession session = sessionMapper.lockSessionById(uploadId);
        if (session == null || !session.getExpireTime().before(new Date())) return;
        for (FileUploadPart part : partMapper.selectParts(uploadId))
            client.removeObject(RemoveObjectArgs.builder().bucket(session.getBucketName()).object(part.getObjectName()).build());
        sessionMapper.deleteSession(uploadId);
    }

    private FileUploadSession lockActiveSession(String uploadId)
    {
        FileUploadSession session = sessionMapper.lockSessionById(uploadId);
        checkSession(session);
        checkExpiry(session);
        if (!"UPLOADING".equals(session.getStatus())) throw new IllegalStateException("upload is not active");
        return session;
    }

    private void checkSession(FileUploadSession session)
    {
        if (session == null) throw new IllegalArgumentException("upload session not found");
        if (!SecurityUtils.isAdmin() && !currentUser().equals(session.getCreateBy()))
            throw new IllegalArgumentException("upload session belongs to another user");
    }

    private void checkFileOwner(SysFile file)
    {
        if (file != null && !SecurityUtils.isAdmin() && !currentUser().equals(file.getCreateBy()))
            throw new IllegalArgumentException("file belongs to another user");
    }

    private void checkExpiry(FileUploadSession session)
    {
        if ("UPLOADING".equals(session.getStatus()) && session.getExpireTime().before(new Date()))
            throw new IllegalStateException("upload session expired; cancel it and create a new session");
    }

    private void deleteOnRollback(String bucket, String object)
    {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization()
        {
            @Override
            public void afterCompletion(int status)
            {
                if (status == STATUS_ROLLED_BACK) removeQuietly(bucket, object);
            }
        });
    }

    private void removeQuietly(String bucket, String object)
    {
        try { client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(object).build()); }
        catch (Exception e) { log.error("Unable to remove MinIO object {}/{}", bucket, object, e); }
    }

    private void validateSize(long size)
    {
        if (size <= 0 || size > maxSize) throw new IllegalArgumentException("file size must be between 1 and " + maxSize + " bytes");
    }

    private void validateBizId(String bizId)
    {
        if (bizId != null && bizId.length() > 128) throw new IllegalArgumentException("bizId must not exceed 128 characters");
    }

    private void refreshSessionState(FileUploadSession session)
    {
        List<FileUploadPart> parts = partMapper.selectParts(session.getUploadId());
        session.setUploadedChunks(parts.size());
        session.setUploadedSize(parts.stream().mapToLong(FileUploadPart::getPartSize).sum());
        sessionMapper.updateUploadedState(session);
    }

    private void ensureBucket() throws Exception
    {
        if (!client.bucketExists(BucketExistsArgs.builder().bucket(minioConfig.getBucketName()).build()))
            client.makeBucket(MakeBucketArgs.builder().bucket(minioConfig.getBucketName()).build());
    }

    private void validateBusiness(String primaryBiz, String secondaryBiz)
    {
        String primary = FilePrimaryBusiness.fromCode(primaryBiz).getCode();
        String secondary = FileSecondaryBusiness.fromCode(secondaryBiz).getCode();
        if (!FilePrimaryBusiness.contains(primary) || !FileSecondaryBusiness.matches(primary, secondary))
            throw new IllegalArgumentException("unsupported file business: " + primary + "/" + secondary);
    }

    private void setAccessUrls(SysFile file)
    {
        String domain = fileDomain == null ? "" : fileDomain.replaceAll("/$", "");
        if (FileSecondaryBusiness.allowsAnonymousRead(file.getPrimaryBiz(), file.getSecondaryBiz())) domain += "/public";
        file.setPreviewUrl(domain + "/preview/" + file.getFileId());
        file.setDownloadUrl(domain + "/download/" + file.getFileId());
    }

    private String buildObjectName(String originalName)
    {
        String suffix = extension(originalName);
        return String.format("%tY/%<tm/%<td/%s%s", new Date(), UUID.randomUUID().toString().replace("-", ""), suffix.isEmpty() ? "" : "." + suffix);
    }

    private String safeOriginalName(String name)
    {
        String result = StringUtils.isEmpty(name) ? "unnamed" : FilenameUtils.getName(name);
        if (result.isBlank() || result.length() > 255 || result.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("invalid file name");
        if (extension(result).length() > 32) throw new IllegalArgumentException("file extension is too long");
        return result;
    }

    private String extension(String name)
    {
        return FilenameUtils.getExtension(name).toLowerCase(Locale.ROOT);
    }

    private String currentUser()
    {
        String username = SecurityUtils.getUsername();
        return StringUtils.isEmpty(username) ? "system" : username;
    }
}
