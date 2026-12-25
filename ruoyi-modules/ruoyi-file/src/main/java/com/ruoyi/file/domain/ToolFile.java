package com.ruoyi.file.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 工具箱临时文件元数据，文件内容存放在 MinIO 私有桶。 */
@TableName("sys_tool_file")
public class ToolFile
{
    @TableId(value = "file_key", type = IdType.INPUT)
    private String fileKey;

    @TableField("member_id")
    private Long memberId;

    @TableField("is_output")
    private Boolean output;

    @TableField("file_size")
    private Long fileSize;

    @TableField("expire_at")
    private Long expireAt;

    public String getFileKey() { return fileKey; }
    public void setFileKey(String fileKey) { this.fileKey = fileKey; }

    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }

    public Boolean getOutput() { return output; }
    public void setOutput(Boolean output) { this.output = output; }

    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }

    public Long getExpireAt() { return expireAt; }
    public void setExpireAt(Long expireAt) { this.expireAt = expireAt; }
}
