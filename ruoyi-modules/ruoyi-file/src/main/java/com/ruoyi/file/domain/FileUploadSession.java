package com.ruoyi.file.domain;

import java.util.Date;

public class FileUploadSession
{
    private String uploadId;
    private String primaryBiz;
    private String secondaryBiz;
    private String bizId;
    private String originalName;
    private String bucketName;
    private String objectName;
    private Long fileSize;
    private String fileSuffix;
    private String contentType;
    private String fileHash;
    private Long chunkSize;
    private Integer totalChunks;
    private Integer uploadedChunks;
    private Long uploadedSize;
    private String status;
    private Long fileId;
    private String createBy;
    private Date createTime;
    private Date updateTime;
    private Date expireTime;

    public String getUploadId() { return uploadId; }
    public void setUploadId(String uploadId) { this.uploadId = uploadId; }
    public String getPrimaryBiz() { return primaryBiz; }
    public void setPrimaryBiz(String primaryBiz) { this.primaryBiz = primaryBiz; }
    public String getSecondaryBiz() { return secondaryBiz; }
    public void setSecondaryBiz(String secondaryBiz) { this.secondaryBiz = secondaryBiz; }
    public String getBizId() { return bizId; }
    public void setBizId(String bizId) { this.bizId = bizId; }
    public String getOriginalName() { return originalName; }
    public void setOriginalName(String originalName) { this.originalName = originalName; }
    public String getBucketName() { return bucketName; }
    public void setBucketName(String bucketName) { this.bucketName = bucketName; }
    public String getObjectName() { return objectName; }
    public void setObjectName(String objectName) { this.objectName = objectName; }
    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }
    public String getFileSuffix() { return fileSuffix; }
    public void setFileSuffix(String fileSuffix) { this.fileSuffix = fileSuffix; }
    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }
    public String getFileHash() { return fileHash; }
    public void setFileHash(String fileHash) { this.fileHash = fileHash; }
    public Long getChunkSize() { return chunkSize; }
    public void setChunkSize(Long chunkSize) { this.chunkSize = chunkSize; }
    public Integer getTotalChunks() { return totalChunks; }
    public void setTotalChunks(Integer totalChunks) { this.totalChunks = totalChunks; }
    public Integer getUploadedChunks() { return uploadedChunks; }
    public void setUploadedChunks(Integer uploadedChunks) { this.uploadedChunks = uploadedChunks; }
    public Long getUploadedSize() { return uploadedSize; }
    public void setUploadedSize(Long uploadedSize) { this.uploadedSize = uploadedSize; }
    public String getStatus() { return status; }
    public Long getFileId() { return fileId; }
    public void setFileId(Long fileId) { this.fileId = fileId; }
    public void setStatus(String status) { this.status = status; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
    public Date getExpireTime() { return expireTime; }
    public void setExpireTime(Date expireTime) { this.expireTime = expireTime; }
}
