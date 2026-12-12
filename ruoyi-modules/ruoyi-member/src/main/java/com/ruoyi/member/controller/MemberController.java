package com.ruoyi.member.controller;

import com.ruoyi.common.core.domain.R;
import com.ruoyi.member.domain.dto.AvatarRequest;
import com.ruoyi.member.domain.dto.CancelRequest;
import com.ruoyi.member.domain.dto.LoginRequest;
import com.ruoyi.member.domain.dto.NicknameRequest;
import com.ruoyi.member.domain.dto.PhoneRequest;
import com.ruoyi.member.domain.vo.MemberLoginResult;
import com.ruoyi.member.domain.vo.MemberProfile;
import com.ruoyi.member.exception.ExpiredSessionException;
import com.ruoyi.member.service.IMemberUserService;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.*;

@RestController
public class MemberController
{
    private final IMemberUserService memberService;

    public MemberController(IMemberUserService memberService)
    {
        this.memberService = memberService;
    }

    @GetMapping("/privacy")
    public R<Map<String, String>> privacy()
    {
        return R.ok(Map.of("privacyVersion", memberService.getPrivacyVersion()));
    }

    @PostMapping("/wx/login")
    public R<MemberLoginResult> login(@Valid @RequestBody LoginRequest request)
    {
        return R.ok(memberService.login(request.code(), request.agreed(), request.privacyVersion()));
    }

    @GetMapping("/me")
    public R<MemberProfile> me(@RequestHeader("Authorization") String token)
    {
        return R.ok(memberService.getProfile(token));
    }

    @PutMapping("/me")
    public R<MemberProfile> rename(@RequestHeader("Authorization") String token,
                                   @Valid @RequestBody NicknameRequest request)
    {
        return R.ok(memberService.updateNickname(token, request.nickname()));
    }

    @PostMapping("/wx/phone")
    public R<MemberProfile> phone(@RequestHeader("Authorization") String token,
                                  @Valid @RequestBody PhoneRequest request)
    {
        return R.ok(memberService.bindPhone(token, request.code()));
    }

    @PutMapping("/avatar")
    public R<MemberProfile> avatar(@RequestHeader("Authorization") String token,
                                   @Valid @RequestBody AvatarRequest request)
    {
        return R.ok(memberService.updateAvatar(token, request.fileId()));
    }

    @PostMapping("/refresh")
    public R<Map<String, Long>> refresh(@RequestHeader("Authorization") String token)
    {
        return R.ok(Map.of("expires_in", memberService.refresh(token)));
    }

    @DeleteMapping("/logout")
    public R<Void> logout(@RequestHeader("Authorization") String token)
    {
        memberService.logout(token);
        return R.ok();
    }

    @DeleteMapping("/me")
    public R<Void> cancel(@RequestHeader("Authorization") String token, @Valid @RequestBody CancelRequest request)
    {
        memberService.cancel(token);
        return R.ok();
    }

    @ExceptionHandler(ExpiredSessionException.class)
    public R<?> expired() { return R.fail(401, "请重新登录"); }

    @ExceptionHandler(DuplicateKeyException.class)
    public R<?> conflict() { return R.fail("手机号已绑定其他账号"); }

    @ExceptionHandler(IllegalArgumentException.class)
    public R<?> invalid(IllegalArgumentException error) { return R.fail(error.getMessage()); }
}
