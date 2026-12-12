package com.ruoyi.member.client;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class WechatClient
{
    private static final ObjectReader JSON = new ObjectMapper().readerFor(JsonNode.class)
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    public record Identity(String appId, String openId, String unionId) {}

    private final String appId;
    private final String secret;
    private final StringRedisTemplate redis;
    private final RestClient http;

    @org.springframework.beans.factory.annotation.Autowired
    WechatClient(@Value("${wechat.miniapp.app-id}") String appId,
                 @Value("${wechat.miniapp.app-secret}") String secret,
                 StringRedisTemplate redis, RestClient.Builder builder)
    {
        this(appId, secret, redis, buildClient(builder));
    }

    WechatClient(String appId, String secret, StringRedisTemplate redis, RestClient http)
    {
        this.appId = appId;
        this.secret = secret;
        this.redis = redis;
        this.http = http;
    }

    private static RestClient buildClient(RestClient.Builder builder)
    {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(6000);
        return builder.requestFactory(factory).baseUrl("https://api.weixin.qq.com").build();
    }

    public Identity login(String code)
    {
        checkConfig();
        JsonNode result = send(http.get().uri("/sns/jscode2session?appid={id}&secret={secret}&js_code={code}&grant_type=authorization_code",
                appId, secret, code));
        check(result);
        String openId = result.path("openid").asText("");
        if (openId.isBlank()) throw new IllegalArgumentException("微信登录失败，请重新授权");
        return new Identity(appId, openId, result.path("unionid").asText(null));
    }

    public String phone(String code)
    {
        checkConfig();
        JsonNode result = requestPhone(code, accessToken(false));
        int error = result.path("errcode").asInt();
        if (error == 40001 || error == 40014 || error == 42001)
            result = requestPhone(code, accessToken(true));
        check(result);
        JsonNode info = result.path("phone_info");
        String country = info.path("countryCode").asText("");
        String number = info.path("purePhoneNumber").asText("");
        if (!appId.equals(info.path("watermark").path("appid").asText())
                || !country.matches("[0-9]{1,4}") || !number.matches("[0-9]{4,15}"))
            throw new IllegalArgumentException("微信手机号校验失败");
        return "+" + country + number;
    }

    private JsonNode requestPhone(String code, String token)
    {
        return send(http.post().uri("/wxa/business/getuserphonenumber?access_token={token}", token)
                .body(Map.of("code", code)));
    }

    private synchronized String accessToken(boolean refresh)
    {
        String key = "member:wx:access:" + appId;
        String cached = redis.opsForValue().get(key);
        if (!refresh && StringUtils.hasText(cached)) return cached;
        JsonNode result = send(http.post().uri("/cgi-bin/stable_token")
                .body(Map.of("grant_type", "client_credential", "appid", appId,
                        "secret", secret, "force_refresh", refresh)));
        check(result);
        String token = result.path("access_token").asText("");
        int ttl = result.path("expires_in").asInt();
        if (token.isBlank() || ttl <= 0) throw new IllegalArgumentException("微信凭证获取失败");
        redis.opsForValue().set(key, token, Duration.ofSeconds(Math.max(1, ttl - 300)));
        return token;
    }

    private void checkConfig()
    {
        if (!StringUtils.hasText(appId) || !StringUtils.hasText(secret))
            throw new IllegalArgumentException("未配置小程序凭证");
    }

    private void check(JsonNode body)
    {
        int error = body.path("errcode").asInt();
        if (error != 0) throw new IllegalArgumentException("微信调用失败，错误码 " + error);
    }

    private JsonNode send(RestClient.RequestHeadersSpec<?> request)
    {
        try
        {
            byte[] bytes = request.retrieve().body(byte[].class);
            if (bytes != null && bytes.length > 0)
            {
                JsonNode body = JSON.readTree(bytes);
                if (body != null && body.isObject()) return body;
            }
        }
        catch (RestClientException | IOException ignored)
        {
            // 异常详情可能包含敏感 URL 或响应内容，统一返回通用提示。
        }
        throw new IllegalArgumentException("微信服务暂时不可用");
    }
}
