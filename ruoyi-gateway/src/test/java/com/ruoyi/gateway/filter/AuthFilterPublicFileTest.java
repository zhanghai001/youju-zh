package com.ruoyi.gateway.filter;

import com.ruoyi.common.core.constant.SecurityConstants;
import com.ruoyi.common.redis.service.RedisService;
import com.ruoyi.gateway.config.properties.IgnoreWhiteProperties;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthFilterPublicFileTest
{
    private AuthFilter filter;
    private RedisService redis;

    @BeforeEach
    void setUp()
    {
        filter = new AuthFilter();
        redis = mock(RedisService.class);
        ReflectionTestUtils.setField(filter, "ignoreWhite", new IgnoreWhiteProperties());
        ReflectionTestUtils.setField(filter, "redisService", redis);
    }

    @Test
    void publicGetPassesWithoutRedisAndRemovesUntrustedIdentity()
    {
        for (String operation : new String[] {"preview", "download"})
        {
            var request = MockServerHttpRequest.get("/file/public/" + operation + "/42")
                    .header(SecurityConstants.FROM_SOURCE, "inner")
                    .header(SecurityConstants.DETAILS_USER_ID, "1")
                    .header(SecurityConstants.DETAILS_USERNAME, "admin")
                    .header(SecurityConstants.USER_KEY, "forged")
                    .header(SecurityConstants.AUTHORIZATION_HEADER, "invalid-token").build();
            AtomicBoolean passed = new AtomicBoolean();
            filter.filter(MockServerWebExchange.from(request), exchange -> {
                passed.set(true);
                for (String header : new String[] {SecurityConstants.FROM_SOURCE, SecurityConstants.DETAILS_USER_ID,
                        SecurityConstants.DETAILS_USERNAME, SecurityConstants.USER_KEY, SecurityConstants.AUTHORIZATION_HEADER})
                    assertFalse(exchange.getRequest().getHeaders().containsKey(header));
                return Mono.empty();
            }).block();
            assertTrue(passed.get());
        }
        verifyNoInteractions(redis);
    }

    @Test
    void privateAndWriteRoutesStillRequireLogin()
    {
        for (String path : new String[] {"/file/preview/42", "/file/info/42", "/file/list", "/file/upload",
                "/file/public/preview/42/extra", "/file/public/download/not-an-id", "/file/public/preview/0"})
            assertLoginRequired(HttpMethod.GET, path);
        assertLoginRequired(HttpMethod.POST, "/file/public/preview/42");
        assertLoginRequired(HttpMethod.DELETE, "/file/public/download/42");
    }

    private void assertLoginRequired(HttpMethod method, String path)
    {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.method(method, path).build());
        AtomicBoolean passed = new AtomicBoolean();
        filter.filter(exchange, ignored -> { passed.set(true); return Mono.empty(); }).block();
        assertFalse(passed.get(), method + " " + path);
        assertTrue(exchange.getResponse().getBodyAsString().block().contains("401"));
    }
}
