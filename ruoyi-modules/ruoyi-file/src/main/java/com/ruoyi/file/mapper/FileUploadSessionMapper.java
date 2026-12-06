package com.ruoyi.file.mapper;

import com.ruoyi.file.domain.FileUploadSession;
import org.apache.ibatis.annotations.Mapper;
import java.util.List;

@Mapper
public interface FileUploadSessionMapper
{
    int insertSession(FileUploadSession session);
    FileUploadSession selectSessionById(String uploadId);
    FileUploadSession lockSessionById(String uploadId);
    int updateUploadedState(FileUploadSession session);
    int finishSession(FileUploadSession session);
    int deleteSession(String uploadId);
    List<String> selectExpiredSessionIds();
}
