package com.ruoyi.file.service;

import java.io.InputStream;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/** 会员文件业务复用现有文件服务及其 SysFileMapper。 */
public interface IMemberFileService
{
    record Download(InputStream input, long size) {}

    /** 会话无效时返回 null。 */
    Map<String, String> upload(String token, MultipartFile file, boolean avatar) throws Exception;

    /** 会话无效时返回 null，调用方负责关闭输入流。 */
    Download download(String token, long fileId) throws Exception;
}
