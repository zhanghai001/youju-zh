package com.ruoyi.file.domain.dto;

import java.util.List;

public class ChunkUploadStatus
{
    private String uploadId;
    private Long chunkSize;
    private Integer totalChunks;
    private List<Integer> uploadedParts;
    private Long uploadedSize;
    private String status;
    private Long fileId;

    public String getUploadId() { return uploadId; }
    public void setUploadId(String uploadId) { this.uploadId = uploadId; }
    public Long getChunkSize() { return chunkSize; }
    public void setChunkSize(Long chunkSize) { this.chunkSize = chunkSize; }
    public Integer getTotalChunks() { return totalChunks; }
    public void setTotalChunks(Integer totalChunks) { this.totalChunks = totalChunks; }
    public List<Integer> getUploadedParts() { return uploadedParts; }
    public void setUploadedParts(List<Integer> uploadedParts) { this.uploadedParts = uploadedParts; }
    public Long getUploadedSize() { return uploadedSize; }
    public void setUploadedSize(Long uploadedSize) { this.uploadedSize = uploadedSize; }
    public String getStatus() { return status; }
    public Long getFileId() { return fileId; }
    public void setFileId(Long fileId) { this.fileId = fileId; }
    public void setStatus(String status) { this.status = status; }
}
