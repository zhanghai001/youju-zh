package com.ruoyi.file.service.impl;

import com.ruoyi.common.core.context.SecurityContextHolder;
import com.ruoyi.file.service.IMemberFileService;
import com.ruoyi.common.redis.service.MemberSessions;
import com.ruoyi.file.service.ISysFileService;
import com.ruoyi.system.api.domain.SysFile;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class MemberFileServiceImpl implements IMemberFileService
{
    private final ISysFileService files;
    private final MemberSessions sessions;
    private final StringRedisTemplate redis;

    public MemberFileServiceImpl(ISysFileService files, StringRedisTemplate redis)
    {
        this.files = files;
        this.sessions = new MemberSessions(redis);
        this.redis = redis;
    }

    private String owner(long id)
    {
        // 禁止借用后台管理员身份，文件归属和业务 ID 均由服务端生成。
        SecurityContextHolder.setUserId("0");
        String name = "member:" + id;
        SecurityContextHolder.setUserName(name);
        return name;
    }

    @Override
    public Map<String, String> upload(String token, MultipartFile file, boolean avatar) throws Exception
    {
        Long id = sessions.resolve(token);
        if (id == null) return null;
        if (file.isEmpty() || file.getSize() > (avatar ? 2L : 10L) * 1024 * 1024)
            throw new IllegalArgumentException("文件为空或超过大小限制");
        if (avatar && !validAvatar(file)) throw new IllegalArgumentException("头像仅支持有效的 JPEG 或 PNG，边长不超过 4096");
        String name = owner(id);
        SysFile saved = files.uploadFile(file, "COMMON", "GENERAL", name);
        if (avatar)
            redis.opsForValue().set(MemberSessions.avatarKey(id, saved.getFileId()), "1", Duration.ofMinutes(30));
        return Map.of("fileId", saved.getFileId().toString(), "downloadUrl",
                "/file/member/download/" + saved.getFileId());
    }

    private boolean validAvatar(MultipartFile file)
    {
        try (var input = file.getInputStream(); var stream = new MemoryCacheImageInputStream(input))
        {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return false;
            var reader = readers.next();
            try
            {
                if (!reader.getFormatName().matches("(?i)jpeg|png")) return false;
                reader.setInput(stream);
                return reader.getWidth(0) <= 4096 && reader.getHeight(0) <= 4096 && reader.read(0) != null;
            }
            finally { reader.dispose(); }
        }
        catch (IOException | IllegalArgumentException e) { return false; }
    }

    @Override
    public Download download(String token, long fileId) throws Exception
    {
        Long id = sessions.resolve(token);
        if (id == null) return null;
        String name = owner(id);
        SysFile file = files.selectFileById(fileId);
        if (file == null || !name.equals(file.getCreateBy()) || !name.equals(file.getBizId()))
            throw new SecurityException("无权访问文件");
        return new Download(files.openFile(fileId), file.getFileSize());
    }
}
