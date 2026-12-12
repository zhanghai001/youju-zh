package com.ruoyi.member.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ruoyi.common.redis.service.MemberSessions;
import com.ruoyi.member.client.WechatClient;
import com.ruoyi.member.domain.MemberUser;
import com.ruoyi.member.domain.vo.MemberLoginResult;
import com.ruoyi.member.domain.vo.MemberProfile;
import com.ruoyi.member.exception.ExpiredSessionException;
import com.ruoyi.member.mapper.MemberUserMapper;
import com.ruoyi.member.service.IMemberUserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MemberUserServiceImpl extends ServiceImpl<MemberUserMapper, MemberUser> implements IMemberUserService
{
    private static final int ACTIVE = 0;
    private static final int CANCELLED = 2;

    private final WechatClient wechat;
    private final StringRedisTemplate redis;
    private final MemberSessions sessions;
    private final TransactionTemplate transactions;
    private final String privacyVersion;

    public MemberUserServiceImpl(WechatClient wechat, StringRedisTemplate redis, TransactionTemplate transactions,
                                 @Value("${member.privacy-version}") String privacyVersion)
    {
        this.wechat = wechat;
        this.redis = redis;
        this.sessions = new MemberSessions(redis);
        this.transactions = transactions;
        this.privacyVersion = privacyVersion;
    }

    @Override
    public String getPrivacyVersion()
    {
        return privacyVersion;
    }

    @Override
    public MemberLoginResult login(String code, boolean agreed, String version)
    {
        if (!agreed || !privacyVersion.equals(version))
            throw new IllegalArgumentException("请阅读并同意当前版本隐私协议");

        // 微信网络请求在事务外执行，注册、锁定和更新登录记录使用同一事务。
        WechatClient.Identity identity = wechat.login(code);
        return transactions.execute(status -> {
            MemberUser member = new MemberUser();
            member.setAppId(identity.appId());
            member.setOpenId(identity.openId());
            member.setUnionId(identity.unionId());
            member.setPrivacyVersion(privacyVersion);
            baseMapper.registerIfAbsent(member);
            Long id = baseMapper.lockActiveId(member);
            if (id == null) throw new IllegalArgumentException("账号已停用");
            member.setId(id);
            baseMapper.recordLogin(member);
            MemberProfile profile = activeProfile(id);
            return new MemberLoginResult(sessions.issue(id), MemberSessions.TTL.toSeconds(), profile);
        });
    }

    @Override
    public MemberProfile getProfile(String token)
    {
        return activeProfile(sessionId(token));
    }

    @Override
    public MemberProfile updateNickname(String token, String nickname)
    {
        long id = sessionId(token);
        lambdaUpdate().eq(MemberUser::getId, id).eq(MemberUser::getStatus, ACTIVE)
                .set(MemberUser::getNickname, nickname.strip()).update();
        return activeProfile(id);
    }

    @Override
    public MemberProfile bindPhone(String token, String code)
    {
        long id = requireActive(token);
        String phone = wechat.phone(code);
        lambdaUpdate().eq(MemberUser::getId, id).eq(MemberUser::getStatus, ACTIVE)
                .set(MemberUser::getPhone, phone).update();
        return activeProfile(id);
    }

    @Override
    public MemberProfile updateAvatar(String token, long fileId)
    {
        long id = requireActive(token);
        if (!Boolean.TRUE.equals(redis.hasKey(MemberSessions.avatarKey(id, fileId))))
            throw new IllegalArgumentException("请重新上传本人的头像");
        lambdaUpdate().eq(MemberUser::getId, id).eq(MemberUser::getStatus, ACTIVE)
                .set(MemberUser::getAvatarFileId, fileId).update();
        return activeProfile(id);
    }

    @Override
    public long refresh(String token)
    {
        if (!sessions.change(requireActive(token), token, false)) throw new ExpiredSessionException();
        return MemberSessions.TTL.toSeconds();
    }

    @Override
    public void logout(String token)
    {
        if (!sessions.change(requireActive(token), token, true)) throw new ExpiredSessionException();
    }

    @Override
    @Transactional
    public void cancel(String token)
    {
        long id = requireActive(token);
        boolean changed = lambdaUpdate().eq(MemberUser::getId, id).eq(MemberUser::getStatus, ACTIVE)
                .set(MemberUser::getStatus, CANCELLED).set(MemberUser::getNickname, "已注销")
                .set(MemberUser::getOpenId, null).set(MemberUser::getUnionId, null)
                .set(MemberUser::getPhone, null).set(MemberUser::getAvatarFileId, null).update();
        if (!changed || !sessions.change(id, token, true)) throw new ExpiredSessionException();
    }

    private long sessionId(String token)
    {
        Long id = sessions.resolve(token);
        if (id == null) throw new ExpiredSessionException();
        return id;
    }

    private long requireActive(String token)
    {
        long id = sessionId(token);
        if (!lambdaQuery().eq(MemberUser::getId, id).eq(MemberUser::getStatus, ACTIVE).exists())
        {
            sessions.revoke(id);
            throw new ExpiredSessionException();
        }
        return id;
    }

    private MemberProfile activeProfile(long id)
    {
        MemberUser user = lambdaQuery()
                .select(MemberUser::getId, MemberUser::getNickname, MemberUser::getAvatarFileId, MemberUser::getPhone)
                .eq(MemberUser::getId, id).eq(MemberUser::getStatus, ACTIVE).one();
        if (user == null)
        {
            sessions.revoke(id);
            throw new ExpiredSessionException();
        }
        String phone = user.getPhone();
        Long avatar = user.getAvatarFileId();
        return new MemberProfile(user.getId().toString(), user.getNickname(), avatar == null ? null : avatar.toString(),
                phone == null ? null : "****" + phone.substring(Math.max(0, phone.length() - 4)));
    }
}
