package com.ruoyi.common.redis.service;

import java.time.Duration;
import java.util.UUID;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/** 会员独立会话。每个账号只保留最近一次登录，续期和退出均需匹配当前凭证。 */
public class MemberSessions
{
    public static final Duration TTL = Duration.ofDays(7);
    private static final String PREFIX = "member:session:";
    private static final DefaultRedisScript<Long> CHANGE = new DefaultRedisScript<>("""
        if redis.call('get', KEYS[1]) ~= ARGV[1] then return 0 end
        if ARGV[2] == '0' then return redis.call('del', KEYS[1]) end
        return redis.call('expire', KEYS[1], ARGV[2])
        """, Long.class);
    private final StringRedisTemplate redis;

    public MemberSessions(StringRedisTemplate redis)
    {
        this.redis = redis;
    }

    public String issue(long id)
    {
        String token = "mp_" + id + "_" + UUID.randomUUID();
        redis.opsForValue().set(PREFIX + id, token, TTL);
        return token;
    }

    public static boolean matches(String header)
    {
        return header != null && header.matches("Bearer mp_[1-9][0-9]{0,17}_[a-f0-9-]{36}");
    }

    public Long resolve(String header)
    {
        if (!matches(header)) return null;
        String token = header.substring(7);
        long id = Long.parseLong(token.split("_")[1]);
        return token.equals(redis.opsForValue().get(PREFIX + id)) ? id : null;
    }

    public boolean change(long id, String header, boolean logout)
    {
        return Long.valueOf(1).equals(redis.execute(CHANGE, List.of(PREFIX + id), header.substring(7),
                logout ? "0" : Long.toString(TTL.toSeconds())));
    }

    public void revoke(long id)
    {
        redis.delete(PREFIX + id);
    }

    public static String avatarKey(long id, long fileId)
    {
        return "member:avatar:" + id + ":" + fileId;
    }
}
