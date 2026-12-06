package com.ruoyi.file.service;

import com.ruoyi.common.core.context.SecurityContextHolder;
import com.ruoyi.file.config.MinioConfig;
import com.ruoyi.file.domain.FileUploadPart;
import com.ruoyi.file.domain.FileUploadSession;
import com.ruoyi.file.domain.dto.ChunkUploadInitRequest;
import com.ruoyi.file.mapper.FileUploadPartMapper;
import com.ruoyi.file.mapper.FileUploadSessionMapper;
import com.ruoyi.file.mapper.SysFileMapper;
import com.ruoyi.system.api.domain.SysFile;
import com.ruoyi.system.api.domain.dto.FileQuery;
import com.ruoyi.system.api.enums.FileSecondaryBusiness;
import io.minio.BucketExistsArgs;
import io.minio.MinioClient;
import io.minio.ObjectWriteResponse;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinioSysFileServiceImplTest
{
    private MinioClient client;
    private SysFileMapper files;
    private FileUploadSessionMapper sessions;
    private FileUploadPartMapper parts;
    private MinioSysFileServiceImpl service;

    @BeforeEach
    void setUp()
    {
        client = mock(MinioClient.class);
        files = mock(SysFileMapper.class);
        sessions = mock(FileUploadSessionMapper.class);
        parts = mock(FileUploadPartMapper.class);
        MinioConfig config = new MinioConfig();
        config.setBucketName("test");
        service = new MinioSysFileServiceImpl(config, client, files, sessions, parts);
        ReflectionTestUtils.setField(service, "fileDomain", "http://localhost:9300");
        ReflectionTestUtils.setField(service, "maxSize", 10L * 1024 * 1024 * 1024);
        SecurityContextHolder.setUserName("alice");
        SecurityContextHolder.setUserId("2");
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown()
    {
        TransactionSynchronizationManager.clearSynchronization();
        SecurityContextHolder.remove();
    }

    @Test
    void ordinaryUploadPersistsMetadataAndBuildsUrlsAfterGeneratedId() throws Exception
    {
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
        ObjectWriteResponse uploaded = mock(ObjectWriteResponse.class);
        when(uploaded.etag()).thenReturn("etag");
        when(client.putObject(any(PutObjectArgs.class))).thenReturn(uploaded);
        doAnswer(call -> { call.<SysFile>getArgument(0).setFileId(42L); return 1; }).when(files).insertFile(any());

        SysFile result = service.uploadFile(new MockMultipartFile("file", "report.txt", "text/plain", new byte[] {1}), null, null, "biz-1");

        assertEquals("COMMON", result.getPrimaryBiz());
        assertEquals("GENERAL", result.getSecondaryBiz());
        assertEquals("http://localhost:9300/preview/42", result.getUrl());
        assertEquals("http://localhost:9300/download/42", result.getDownloadUrl());
        assertEquals("biz-1", result.getBizId());
        verify(files).updateFileUrls(result);
    }

    @Test
    void rollbackCompensatesUploadedObject() throws Exception
    {
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
        ObjectWriteResponse uploaded = mock(ObjectWriteResponse.class);
        when(client.putObject(any(PutObjectArgs.class))).thenReturn(uploaded);
        when(files.insertFile(any())).thenThrow(new IllegalStateException("database unavailable"));
        assertThrows(IllegalStateException.class, () -> service.uploadFile(
                new MockMultipartFile("file", "a.txt", "text/plain", new byte[] {1}), null, null, null));
        for (TransactionSynchronization hook : TransactionSynchronizationManager.getSynchronizations())
            hook.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        verify(client).removeObject(any(RemoveObjectArgs.class));
    }

    @Test
    void invalidBusinessIsRejectedBeforeStorage() throws Exception
    {
        assertThrows(IllegalArgumentException.class, () -> service.uploadFile(
                new MockMultipartFile("file", "a.txt", "text/plain", new byte[] {1}), "UNKNOWN", "GENERAL", null));
        verifyNoInteractions(client, files);
    }

    @Test
    void invalidChunkSizeIsRejected() throws Exception
    {
        ChunkUploadInitRequest request = new ChunkUploadInitRequest();
        request.setFileName("a.bin");
        request.setFileSize(1024L);
        request.setChunkSize(1024L);
        assertThrows(IllegalArgumentException.class, () -> service.initChunkUpload(request));
        verifyNoInteractions(client, sessions);
    }

    @Test
    void repeatedCompletionReturnsSameFileWithoutComposing() throws Exception
    {
        FileUploadSession session = session("COMPLETED");
        session.setFileId(42L);
        when(sessions.lockSessionById("upload-1")).thenReturn(session);
        SysFile file = new SysFile();
        file.setFileId(42L);
        file.setCreateBy("alice");
        when(files.selectFileById(42L)).thenReturn(file);
        assertSame(file, service.completeChunkUpload("upload-1"));
        verifyNoInteractions(client, parts);
        verify(files, never()).insertFile(any());
    }

    @Test
    void incompleteUploadCannotBeCompleted() throws Exception
    {
        when(sessions.lockSessionById("upload-1")).thenReturn(session("UPLOADING"));
        when(parts.selectParts("upload-1")).thenReturn(List.of());
        assertThrows(IllegalStateException.class, () -> service.completeChunkUpload("upload-1"));
        verifyNoInteractions(client, files);
    }

    @Test
    void incorrectFinalChunkIsRejectedBeforeStorage() throws Exception
    {
        FileUploadSession session = session("UPLOADING");
        session.setTotalChunks(1);
        session.setChunkSize(5 * 1024 * 1024L);
        session.setFileSize(2L);
        when(sessions.lockSessionById("upload-1")).thenReturn(session);
        assertThrows(IllegalArgumentException.class, () -> service.uploadChunk("upload-1", 1,
                new MockMultipartFile("file", new byte[] {1})));
        verifyNoInteractions(client, parts);
    }

    @Test
    void anotherUsersSessionCannotBeRead()
    {
        FileUploadSession session = session("UPLOADING");
        session.setCreateBy("bob");
        when(sessions.selectSessionById("upload-1")).thenReturn(session);
        assertThrows(IllegalArgumentException.class, () -> service.getChunkUploadStatus("upload-1"));
    }

    @Test
    void anotherUsersFileCannotBeRead()
    {
        SysFile file = new SysFile();
        file.setCreateBy("bob");
        when(files.selectFileById(9L)).thenReturn(file);
        assertThrows(IllegalArgumentException.class, () -> service.selectFileById(9L));
    }

    @Test
    void listScopeCannotBeSuppliedByCaller()
    {
        FileQuery query = new FileQuery();
        query.setCreateBy("bob");
        query.setFileIds(List.of());
        service.selectFileList(query);
        ArgumentCaptor<FileQuery> captor = ArgumentCaptor.forClass(FileQuery.class);
        verify(files).selectFileList(captor.capture());
        assertEquals("alice", captor.getValue().getCreateBy());
        assertTrue(captor.getValue().getFileIds().isEmpty());
    }

    @Test
    void publicBusinessUploadsKeepCanonicalCodesAndPublicUrls() throws Exception
    {
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
        ObjectWriteResponse uploaded = mock(ObjectWriteResponse.class);
        when(client.putObject(any(PutObjectArgs.class))).thenReturn(uploaded);
        doAnswer(call -> { call.<SysFile>getArgument(0).setFileId(42L); return 1; }).when(files).insertFile(any());
        for (String[] business : List.of(new String[] {"USER", "IMAGES", "user", "images"},
                new String[] {"IMPORT", "EXCEL", "Import", "excel"}))
        {
            SysFile result = service.uploadFile(new MockMultipartFile("file", "image.png", "image/png", new byte[] {1}),
                    business[0], business[1], "2");
            assertEquals(business[2], result.getPrimaryBiz());
            assertEquals(business[3], result.getSecondaryBiz());
            assertEquals("http://localhost:9300/public/preview/42", result.getPreviewUrl());
            assertEquals("http://localhost:9300/public/download/42", result.getDownloadUrl());
        }
    }

    @Test
    void publicPolicyRejectsUnregisteredAndMismatchedBusinesses()
    {
        assertTrue(FileSecondaryBusiness.allowsAnonymousRead("user", "images"));
        assertTrue(FileSecondaryBusiness.allowsAnonymousRead("Import", "excel"));
        assertFalse(FileSecondaryBusiness.allowsAnonymousRead("user", "excel"));
        assertFalse(FileSecondaryBusiness.allowsAnonymousRead("COMMON", "GENERAL"));
        assertFalse(FileSecondaryBusiness.allowsAnonymousRead(null, null));
    }

    @Test
    void anonymousLookupCanReadOnlyRegisteredPublicBusinesses() throws Exception
    {
        SecurityContextHolder.remove();
        SysFile file = new SysFile();
        file.setCreateBy("bob");
        file.setPrimaryBiz("user");
        file.setSecondaryBiz("images");
        when(files.selectFileById(9L)).thenReturn(file);
        assertSame(file, service.selectPublicFileById(9L));
        file.setPrimaryBiz("Import");
        file.setSecondaryBiz("excel");
        assertSame(file, service.selectPublicFileById(9L));
        file.setPrimaryBiz("COMMON");
        file.setSecondaryBiz("GENERAL");
        assertNull(service.selectPublicFileById(9L));
        assertThrows(IllegalArgumentException.class, () -> service.openPublicFile(9L));
        assertNull(service.selectPublicFileById(404L));
        verifyNoInteractions(client);
    }

    @Test
    void publicFilesStillRequireOwnershipForDeletion() throws Exception
    {
        SysFile file = new SysFile();
        file.setCreateBy("bob");
        file.setPrimaryBiz("user");
        file.setSecondaryBiz("images");
        when(files.selectFileById(9L)).thenReturn(file);
        assertThrows(IllegalArgumentException.class, () -> service.deleteFile(9L));
        verify(files, never()).deleteFileById(any());
        verifyNoInteractions(client);
    }

    @Test
    void publicChunkUploadStoresCanonicalBusinessCodes() throws Exception
    {
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
        ChunkUploadInitRequest request = new ChunkUploadInitRequest();
        request.setFileName("image.png");
        request.setFileSize(1L);
        request.setPrimaryBiz("IMPORT");
        request.setSecondaryBiz("EXCEL");
        FileUploadSession session = service.initChunkUpload(request);
        assertEquals("Import", session.getPrimaryBiz());
        assertEquals("excel", session.getSecondaryBiz());
    }

    @Test
    void mismatchedBusinessCannotBeUploaded() throws Exception
    {
        assertThrows(IllegalArgumentException.class, () -> service.uploadFile(
                new MockMultipartFile("file", "a.png", "image/png", new byte[] {1}), "user", "excel", null));
        verifyNoInteractions(client, files);
    }

    private FileUploadSession session(String status)
    {
        FileUploadSession session = new FileUploadSession();
        session.setUploadId("upload-1");
        session.setCreateBy("alice");
        session.setStatus(status);
        session.setTotalChunks(2);
        session.setExpireTime(new Date(System.currentTimeMillis() + 60000));
        return session;
    }
}
