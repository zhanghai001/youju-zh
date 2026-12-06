package com.ruoyi.file.service;

import com.ruoyi.file.domain.FileUploadSession;
import com.ruoyi.file.domain.dto.ChunkUploadInitRequest;
import com.ruoyi.file.domain.dto.ChunkUploadStatus;
import com.ruoyi.system.api.domain.dto.FileQuery;
import com.ruoyi.system.api.domain.SysFile;
import java.io.InputStream;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;

public interface ISysFileService
{
    SysFile uploadFile(MultipartFile file, String primaryBiz, String secondaryBiz, String bizId) throws Exception;
    SysFile selectFileById(Long fileId);
    List<SysFile> selectFileList(FileQuery query);
    void deleteFile(Long fileId) throws Exception;
    void deleteFileByUrl(String fileUrl) throws Exception;
    InputStream openFile(Long fileId) throws Exception;
    SysFile selectPublicFileById(Long fileId);
    InputStream openPublicFile(Long fileId) throws Exception;
    FileUploadSession initChunkUpload(ChunkUploadInitRequest request) throws Exception;
    void uploadChunk(String uploadId, int partNumber, MultipartFile file) throws Exception;
    ChunkUploadStatus getChunkUploadStatus(String uploadId);
    SysFile completeChunkUpload(String uploadId) throws Exception;
    void cancelChunkUpload(String uploadId) throws Exception;
    void cleanExpiredUpload(String uploadId) throws Exception;
}
