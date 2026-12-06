package com.ruoyi.file.domain.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public class ChunkUploadInitRequest
{
    @NotBlank
    private String fileName;
    @NotNull
    @Min(1)
    private Long fileSize;
    private String contentType;
    private String fileHash;
    private Long chunkSize;
    private String primaryBiz;
    private String secondaryBiz;
    private String bizId;

    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }
    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }
    public String getFileHash() { return fileHash; }
    public void setFileHash(String fileHash) { this.fileHash = fileHash; }
    public Long getChunkSize() { return chunkSize; }
    public void setChunkSize(Long chunkSize) { this.chunkSize = chunkSize; }
    public String getPrimaryBiz() { return primaryBiz; }
    public void setPrimaryBiz(String primaryBiz) { this.primaryBiz = primaryBiz; }
    public String getSecondaryBiz() { return secondaryBiz; }
    public void setSecondaryBiz(String secondaryBiz) { this.secondaryBiz = secondaryBiz; }
    public String getBizId() { return bizId; }
    public void setBizId(String bizId) { this.bizId = bizId; }
}
