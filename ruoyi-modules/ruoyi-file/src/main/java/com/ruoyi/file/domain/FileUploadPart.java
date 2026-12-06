package com.ruoyi.file.domain;

import java.util.Date;

public class FileUploadPart
{
    private String uploadId;
    private Integer partNumber;
    private String objectName;
    private Long partSize;
    private String etag;
    private Date createTime;

    public String getUploadId() { return uploadId; }
    public void setUploadId(String uploadId) { this.uploadId = uploadId; }
    public Integer getPartNumber() { return partNumber; }
    public void setPartNumber(Integer partNumber) { this.partNumber = partNumber; }
    public String getObjectName() { return objectName; }
    public void setObjectName(String objectName) { this.objectName = objectName; }
    public Long getPartSize() { return partSize; }
    public void setPartSize(Long partSize) { this.partSize = partSize; }
    public String getEtag() { return etag; }
    public void setEtag(String etag) { this.etag = etag; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
}
