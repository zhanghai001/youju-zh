package com.ruoyi.file.mapper;

import com.ruoyi.system.api.domain.dto.FileQuery;
import com.ruoyi.system.api.domain.SysFile;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface SysFileMapper
{
    int insertFile(SysFile file);
    int updateFileUrls(SysFile file);
    SysFile selectFileById(Long fileId);
    SysFile selectFileByUrl(String url);
    List<SysFile> selectFileList(FileQuery query);
    int deleteFileById(Long fileId);
    List<SysFile> selectPendingDeletes();
    int markObjectDeleted(Long fileId);
}
