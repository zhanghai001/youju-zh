package com.ruoyi.file.mapper;

import com.ruoyi.file.domain.FileUploadPart;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface FileUploadPartMapper
{
    int upsertPart(FileUploadPart part);
    FileUploadPart selectPart(@Param("uploadId") String uploadId, @Param("partNumber") Integer partNumber);
    List<FileUploadPart> selectParts(String uploadId);
    int deleteParts(String uploadId);
}
