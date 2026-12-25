package com.ruoyi.file.support;

import com.ruoyi.file.config.MinioConfig;
import com.ruoyi.file.domain.ToolFile;
import com.ruoyi.file.domain.vo.ToolDownload;
import io.minio.GetObjectArgs;
import io.minio.ListObjectsArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 临时对象与业务附件隔离，按会员和输入输出用途分区，允许多实例处理。 */
@Component
public class ToolStorage
{
    private static final Logger log = LoggerFactory.getLogger(ToolStorage.class);
    public static final Duration TTL = Duration.ofMinutes(30);
    private static final String PREFIX = "mini-tools/";
    private final MinioClient client;
    private final String bucket;

    public ToolStorage(MinioClient client, MinioConfig config)
    {
        this.client = client;
        this.bucket = config.getBucketName();
    }

    private String objectName(long member, boolean output, String key, boolean legacy)
    {
        if (key == null || !key.matches("[0-9a-f]{32}\\.[a-z0-9]{1,8}"))
            throw new IllegalArgumentException("文件编号无效");
        return PREFIX + (legacy ? "" : "files/") + member + (output ? "/out/" : "/in/") + key;
    }

    public String put(long member, boolean output, String extension, InputStream stream, long size) throws Exception
    {
        String key = UUID.randomUUID().toString().replace("-", "") + "." + extension;
        client.putObject(PutObjectArgs.builder().bucket(bucket).object(objectName(member, output, key, false))
                .stream(stream, size, -1L).contentType("application/octet-stream").build());
        return key;
    }

    public void remove(long member, boolean output, String key) throws Exception
    {
        client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(objectName(member, output, key, false)).build());
    }

    public ToolDownload get(ToolFile file) throws Exception
    {
        return open(objectName(file.getMemberId(), file.getOutput(), file.getFileKey(), false), file.getFileSize());
    }

    /** 兼容升级前尚在有效期内的对象，仅访问原路径。 */
    public ToolDownload getLegacy(long member, boolean output, String key) throws Exception
    {
        return open(objectName(member, output, key, true), null);
    }

    private ToolDownload open(String name, Long size) throws Exception
    {
        try
        {
            if (size == null)
            {
                var stat = client.statObject(StatObjectArgs.builder().bucket(bucket).object(name).build());
                if (!stat.lastModified().toInstant().plus(TTL).isAfter(Instant.now()))
                    throw new IllegalArgumentException("文件已过期，请重新选择");
                size = stat.size();
            }
            var stream = client.getObject(GetObjectArgs.builder().bucket(bucket).object(name).build());
            return new ToolDownload(stream, size);
        }
        catch (ErrorResponseException ex)
        {
            if (!"NoSuchKey".equals(ex.errorResponse().code())) throw ex;
        }
        throw new IllegalArgumentException("文件不存在或已过期，请重新选择");
    }

    public void expire()
    {
        Instant cutoff = Instant.now().minus(TTL);
        var objects = client.listObjects(ListObjectsArgs.builder().bucket(bucket).prefix(PREFIX).recursive(true).build());
        for (var result : objects)
        {
            try
            {
                var item = result.get();
                if (item.lastModified().toInstant().isBefore(cutoff))
                    client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(item.objectName()).build());
            }
            catch (Exception ex)
            {
                log.warn("工具临时文件清理失败", ex);
                return;
            }
        }
    }
}
