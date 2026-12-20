package com.ruoyi.file.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.ruoyi.file.domain.ToolFile;
import com.ruoyi.file.domain.dto.ToolRequest;
import com.ruoyi.file.domain.vo.ToolDownload;
import com.ruoyi.file.domain.vo.ToolResult;
import org.springframework.web.multipart.MultipartFile;

public interface IToolService extends IService<ToolFile>
{
    ToolResult calendar(int year, int month) throws Exception;

    ToolResult query(ToolRequest request) throws Exception;

    String upload(String authorization, MultipartFile file, String extension) throws Exception;

    ToolResult process(String authorization, ToolRequest request) throws Exception;

    ToolDownload download(String authorization, String key) throws Exception;

    void cleanExpiredFiles();
}
