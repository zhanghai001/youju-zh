package com.ruoyi.file.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ruoyi.common.redis.service.MemberSessions;
import com.ruoyi.file.domain.ToolFile;
import com.ruoyi.file.domain.dto.ToolRequest;
import com.ruoyi.file.domain.vo.ToolDownload;
import com.ruoyi.file.domain.vo.ToolResult;
import com.ruoyi.file.mapper.ToolFileMapper;
import com.ruoyi.file.service.IToolService;
import com.ruoyi.file.support.ToolStorage;
import com.ruoyi.file.support.tools.ToolWorker;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ToolServiceImpl extends ServiceImpl<ToolFileMapper, ToolFile> implements IToolService
{
    private static final long MB = 1024L * 1024;
    private static final Set<String> QUERIES = Set.of("query.calendar", "query.qr", "query.password",
            "query.cron", "query.fx", "query.oil");
    private final ToolStorage storage;
    private final ToolWorker worker;
    private final MemberSessions sessions;
    private final Semaphore slots = new Semaphore(2);

    public ToolServiceImpl(ToolStorage storage, ToolWorker worker, StringRedisTemplate redis)
    {
        this.storage = storage;
        this.worker = worker;
        this.sessions = new MemberSessions(redis);
    }

    private long member(String authorization)
    {
        Long id = sessions.resolve(authorization);
        if (id == null) throw new SecurityException("请重新登录小程序");
        return id;
    }

    @Override
    public String upload(String authorization, MultipartFile file, String extension) throws Exception
    {
        long id = member(authorization);
        if (file.isEmpty() || file.getSize() > 50 * MB) throw new IllegalArgumentException("单个文件限 50 MB");
        if (!extension.matches("[a-z0-9]{1,8}")) extension = "bin";
        try (var input = file.getInputStream())
        {
            return storeFile(id, false, extension, input, file.getSize());
        }
    }

    @Override
    public ToolDownload download(String authorization, String key) throws Exception
    {
        return openFile(member(authorization), true, key);
    }

    private String storeFile(long memberId, boolean output, String extension, InputStream input, long size)
            throws Exception
    {
        String key = storage.put(memberId, output, extension, input, size);
        ToolFile file = new ToolFile();
        file.setFileKey(key);
        file.setMemberId(memberId);
        file.setOutput(output);
        file.setFileSize(size);
        file.setExpireAt(System.currentTimeMillis() + ToolStorage.TTL.toMillis());
        try
        {
            if (!save(file)) throw new IllegalStateException("临时文件登记失败");
            return key;
        }
        catch (RuntimeException ex)
        {
            // MinIO 和数据库没有共享事务。补偿失败的对象由过期扫描兜底。
            try { storage.remove(memberId, output, key); }
            catch (Exception cleanup) { ex.addSuppressed(cleanup); }
            throw ex;
        }
    }

    private ToolDownload openFile(long memberId, boolean output, String key) throws Exception
    {
        ToolFile file = getById(key);
        if (file == null) return storage.getLegacy(memberId, output, key);
        if (file.getMemberId() != memberId || file.getOutput() != output || file.getExpireAt() <= System.currentTimeMillis())
            throw new IllegalArgumentException("文件不存在或已过期，请重新选择");
        return storage.get(file);
    }

    @Override
    @Scheduled(initialDelay = 60000, fixedDelay = 60000)
    public void cleanExpiredFiles()
    {
        storage.expire();
        remove(Wrappers.<ToolFile>lambdaQuery().le(ToolFile::getExpireAt, System.currentTimeMillis()));
    }

    @Override
    public ToolResult calendar(int year, int month) throws Exception
    {
        if (year < 1900 || year > 2100 || month < 1 || month > 12) throw new IllegalArgumentException("日期超出范围");
        return execute(0, new ToolRequest("query.month",
                Map.of("year", String.valueOf(year), "month", String.valueOf(month)), List.of()));
    }

    @Override
    public ToolResult query(ToolRequest request) throws Exception
    {
        if (request.action() == null || !QUERIES.contains(request.action()) || !request.files().isEmpty())
            throw new IllegalArgumentException("无效的查询");
        return execute(0, request);
    }

    @Override
    public ToolResult process(String authorization, ToolRequest request) throws Exception
    {
        long id = member(authorization);
        if (request.action() == null || !request.action().matches("(pdf|img|av)\\.[a-z]+")
                || request.files().isEmpty() || request.files().size() > 12)
            throw new IllegalArgumentException("请检查工具名称和文件数量");
        return execute(id, request);
    }

    private ToolResult execute(long id, ToolRequest request) throws Exception
    {
        if (request.values().size() > 32 || request.values().entrySet().stream()
                .mapToLong(e -> e.getKey().length() + e.getValue().length()).sum() > 60000)
            throw new IllegalArgumentException("输入内容过长");
        if (!slots.tryAcquire()) throw new IllegalArgumentException("处理任务较多，请稍后再试");
        try
        {
            return runJob(id, request);
        }
        finally
        {
            slots.release();
        }
    }

    private ToolResult runJob(long memberId, ToolRequest request) throws Exception
    {
        Path folder = Files.createTempDirectory("ruoyi-tool-");
        try
        {
            List<String> names = copyInputs(memberId, request.files(), folder);
            var result = worker.run(folder, new ToolRequest(request.action(), request.values(), names));
            if (result.name() == null) return result;
            return collectResult(memberId, folder, result.name());
        }
        finally
        {
            FileSystemUtils.deleteRecursively(folder);
        }
    }

    private List<String> copyInputs(long memberId, List<String> keys, Path folder) throws Exception
    {
        var names = new ArrayList<String>();
        long size = 0;
        for (String key : keys)
        {
            try (var file = openFile(memberId, false, key))
            {
                size += file.size();
                if (size > 100 * MB) throw new IllegalArgumentException("文件总大小需在 100 MB 以内");
                String name = "source-" + names.size() + key.substring(key.lastIndexOf('.'));
                Files.copy(file.stream(), folder.resolve(name));
                names.add(name);
            }
        }
        return names;
    }

    private ToolResult collectResult(long memberId, Path folder, String name) throws Exception
    {
        if (!name.matches("[A-Za-z0-9_-]+\\.[a-z0-9]{1,8}")) throw new IllegalArgumentException("结果文件名无效");
        Path output = folder.resolve(name);
        long length = Files.size(output);
        if (length == 0 || length > 100 * MB) throw new IllegalArgumentException("结果为空或超过 100 MB");
        if (memberId == 0)
        {
            if (!name.equals("qr.png") || length > MB) throw new IllegalArgumentException("无效的查询结果");
            return ToolResult.image(name, length, Base64.getEncoder().encodeToString(Files.readAllBytes(output)));
        }
        try (var input = Files.newInputStream(output))
        {
            String key = storeFile(memberId, true, name.substring(name.lastIndexOf('.') + 1), input, length);
            return ToolResult.file(name, length, key);
        }
    }
}
