package com.ruoyi.member.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.ruoyi.member.domain.MemberUser;
import com.ruoyi.member.domain.vo.MemberLoginResult;
import com.ruoyi.member.domain.vo.MemberProfile;

public interface IMemberUserService extends IService<MemberUser>
{
    String getPrivacyVersion();

    MemberLoginResult login(String code, boolean agreed, String privacyVersion);

    MemberProfile getProfile(String token);

    MemberProfile updateNickname(String token, String nickname);

    MemberProfile bindPhone(String token, String code);

    MemberProfile updateAvatar(String token, long fileId);

    long refresh(String token);

    void logout(String token);

    void cancel(String token);
}
