package com.ruoyi.member;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import com.ruoyi.member.client.WechatClient;
import com.ruoyi.member.exception.ExpiredSessionException;
import com.ruoyi.member.service.IMemberUserService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.mockito.Answers;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.config.name=member-test", "spring.application.name=ruoyi-member",
    "wechat.miniapp.app-id=test", "wechat.miniapp.app-secret=test",
    "spring.cloud.nacos.config.enabled=false", "spring.cloud.nacos.discovery.enabled=false",
    "spring.cloud.discovery.enabled=false", "spring.cloud.sentinel.enabled=false",
    "spring.cloud.nacos.config.import-check.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:memberweb;MODE=MySQL", "member.privacy-version=test"
})
@AutoConfigureMockMvc
class MemberApplicationTest
{
    @Autowired MockMvc mvc;
    @Autowired IMemberUserService members;
    @Autowired JdbcTemplate db;
    @MockitoBean WechatClient wechat;
    @MockitoBean(answers = Answers.RETURNS_DEEP_STUBS) StringRedisTemplate redis;

    @BeforeEach
    void schema() throws Exception
    {
        String ddl = Files.readString(Path.of("../../sql/ry_member.sql"));
        db.execute(ddl.replace(" CHARACTER SET ascii COLLATE ascii_bin", "")
                .replace(" ENGINE=InnoDB DEFAULT CHARSET=utf8mb4", ""));
        db.execute("TRUNCATE TABLE member_user RESTART IDENTITY");
        when(wechat.login("code")).thenReturn(new WechatClient.Identity("app", "open", null));
        when(wechat.login("other")).thenReturn(new WechatClient.Identity("app", "other", null));
    }

    private String login(String code)
    {
        var result = members.login(code, true, "test");
        when(redis.opsForValue().get("member:session:" + result.user().id())).thenReturn(result.accessToken());
        return "Bearer " + result.accessToken();
    }

    @Test
    void loginContractAndFrozenAccount() throws Exception
    {
        mvc.perform(post("/wx/login").contentType("application/json")
                .content("{\"agreed\":true,\"privacyVersion\":\"test\",\"code\":\"code\"}"))
                .andExpect(jsonPath("$.data.access_token").isString())
                .andExpect(jsonPath("$.data.expires_in").value(604800))
                .andExpect(jsonPath("$.data.user.id").value("1"))
                .andExpect(jsonPath("$.data.user.openId").doesNotExist());
        db.update("update member_user set privacy_version='old'");
        String first = login("code");
        String second = login("code");
        assertNotEquals(first, second);
        assertEquals("test", db.queryForObject("select privacy_version from member_user", String.class));
        assertThrows(ExpiredSessionException.class, () -> members.getProfile(first));
        assertEquals("小明", members.updateNickname(second, " 小明 ").nickname());
        db.update("update member_user set status=1");
        assertThrows(IllegalArgumentException.class, () -> login("code"));
        assertThrows(ExpiredSessionException.class, () -> members.getProfile(second));
    }

    @Test
    void phoneIsUniqueAndMaskedAndAvatarRequiresOwnership()
    {
        String first = login("code");
        String second = login("other");
        when(wechat.phone("phone")).thenReturn("+8613800001234");
        assertEquals("****1234", members.bindPhone(first, "phone").phone());
        assertThrows(DuplicateKeyException.class, () -> members.bindPhone(second, "phone"));
        when(redis.hasKey("member:avatar:1:42")).thenReturn(true);
        assertEquals("42", members.updateAvatar(first, 42).avatarFileId());
        assertThrows(IllegalArgumentException.class, () -> members.updateAvatar(second, 42));
    }

    @Test
    void cancellationRollsBackWhenSessionChanges()
    {
        String token = login("code");
        assertThrows(ExpiredSessionException.class, () -> members.getProfile("Bearer mp_1_" + UUID.randomUUID()));
        when(redis.execute(any(RedisScript.class), anyList(), eq(token.substring(7)), eq("0")))
                .thenReturn(0L, 1L);
        assertThrows(ExpiredSessionException.class, () -> members.cancel(token));
        assertEquals("open", members.getById(1L).getOpenId());
        members.cancel(token);
        assertNull(members.getById(1L).getOpenId());
        assertThrows(ExpiredSessionException.class, () -> members.getProfile(token));
    }

    @Test
    void staleConsentNeverCallsWechat()
    {
        assertThrows(IllegalArgumentException.class, () -> members.login("code", true, "old"));
        verifyNoInteractions(wechat);
    }

    @Test
    void privacyIsPublicButProfileNeedsSession() throws Exception
    {
        mvc.perform(get("/privacy")).andExpect(status().isOk()).andExpect(jsonPath("$.data.privacyVersion").value("test"));
        mvc.perform(get("/me").header("Authorization", "Bearer fake")).andExpect(jsonPath("$.code").value(401));
        mvc.perform(post("/wx/login").contentType("application/json")
                .content("{\"agreed\":true,\"privacyVersion\":\"test\",\"code\":\"\"}"))
                .andExpect(status().isBadRequest());
    }
}
