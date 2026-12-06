package com.ruoyi.system.controller;

import com.ruoyi.common.core.constant.SecurityConstants;
import com.ruoyi.common.core.context.SecurityContextHolder;
import com.ruoyi.common.core.domain.R;
import com.ruoyi.common.security.service.TokenService;
import com.ruoyi.system.api.RemoteFileService;
import com.ruoyi.system.api.domain.SysFile;
import com.ruoyi.system.api.domain.SysUser;
import com.ruoyi.system.api.model.LoginUser;
import com.ruoyi.system.service.ISysUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SysProfileFileBusinessTest
{
    @AfterEach
    void clearContext() { SecurityContextHolder.remove(); }

    @Test
    void avatarUploadBindsCurrentUserAndUsesPublicImageUrl()
    {
        RemoteFileService remote = mock(RemoteFileService.class);
        ISysUserService users = mock(ISysUserService.class);
        TokenService tokens = mock(TokenService.class);
        SysProfileController controller = new SysProfileController();
        ReflectionTestUtils.setField(controller, "remoteFileService", remote);
        ReflectionTestUtils.setField(controller, "userService", users);
        ReflectionTestUtils.setField(controller, "tokenService", tokens);
        LoginUser login = new LoginUser();
        login.setUserid(7L);
        login.setSysUser(new SysUser());
        SecurityContextHolder.set(SecurityConstants.LOGIN_USER, login);
        SysFile uploaded = new SysFile();
        uploaded.setPreviewUrl("http://localhost:9300/public/preview/42");
        MockMultipartFile file = new MockMultipartFile("avatarfile", "avatar.png", "image/png", new byte[] {1});
        when(remote.uploadForBusiness(file, "user", "images", "7")).thenReturn(R.ok(uploaded));
        when(users.updateUserAvatar(7L, uploaded.getPreviewUrl())).thenReturn(true);

        var result = controller.avatar(file);

        assertEquals(uploaded.getPreviewUrl(), result.get("imgUrl"));
        assertEquals(uploaded.getPreviewUrl(), login.getSysUser().getAvatar());
        verify(remote).uploadForBusiness(file, "user", "images", "7");
        verify(remote, never()).upload(any());
        verify(tokens).setLoginUser(login);
    }
}
