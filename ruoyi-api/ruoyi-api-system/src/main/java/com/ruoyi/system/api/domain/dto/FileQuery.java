package com.ruoyi.system.api.domain.dto;

import java.util.List;
import com.fasterxml.jackson.annotation.JsonIgnore;

public class FileQuery
{
    private List<Long> fileIds;
    private String primaryBiz;
    private String secondaryBiz;
    private String bizId;
    @JsonIgnore
    private String createBy;

    public List<Long> getFileIds() { return fileIds; }
    public void setFileIds(List<Long> fileIds) { this.fileIds = fileIds; }
    public String getPrimaryBiz() { return primaryBiz; }
    public void setPrimaryBiz(String primaryBiz) { this.primaryBiz = primaryBiz; }
    public String getSecondaryBiz() { return secondaryBiz; }
    public void setSecondaryBiz(String secondaryBiz) { this.secondaryBiz = secondaryBiz; }
    public String getBizId() { return bizId; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public void setBizId(String bizId) { this.bizId = bizId; }
}
