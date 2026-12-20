package com.ruoyi.gateway.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import com.ruoyi.common.core.constant.CacheConstants;
import com.ruoyi.common.core.constant.HttpStatus;
import com.ruoyi.common.core.constant.SecurityConstants;
import com.ruoyi.common.core.constant.TokenConstants;
import com.ruoyi.common.core.utils.JwtUtils;
import com.ruoyi.common.core.utils.ServletUtils;
import com.ruoyi.common.core.utils.StringUtils;
import com.ruoyi.common.redis.service.RedisService;
import com.ruoyi.common.redis.service.MemberSessions;
import org.springframework.data.redis.core.StringRedisTemplate;
import com.ruoyi.gateway.config.properties.IgnoreWhiteProperties;
import io.jsonwebtoken.Claims;
import reactor.core.publisher.Mono;

/**
 * 网关鉴权
 * 
 * @author ruoyi
 */
@Component
public class AuthFilter implements GlobalFilter, Ordered
{
    private static final Logger log = LoggerFactory.getLogger(AuthFilter.class);

    // 排除过滤的 uri 地址，nacos自行添加
    @Autowired
    private IgnoreWhiteProperties ignoreWhite;

    @Autowired
    private RedisService redisService;

    @Autowired
    private StringRedisTemplate memberRedis;


    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain)
    {
        ServerHttpRequest request = exchange.getRequest();
        ServerHttpRequest.Builder mutate = request.mutate();

        String url = request.getURI().getPath();
        String authorization = request.getHeaders().getFirst(SecurityConstants.AUTHORIZATION_HEADER);
        boolean login = "/member/wx/login".equals(url) && HttpMethod.POST.equals(request.getMethod());
        boolean toolWrite = HttpMethod.POST.equals(request.getMethod()) && url.matches("/file/tools/(upload|process)");
        boolean toolDownload = HttpMethod.GET.equals(request.getMethod())
                && url.matches("/file/tools/download/[0-9a-f]{32}\\.[a-z0-9]{1,8}");
        boolean memberRoute = toolWrite || toolDownload || url.matches("/member/(wx/(login|phone)|me|avatar|refresh|logout|privacy)")
                || url.matches("/file/member/(upload|download/[1-9][0-9]*)");
        if (memberRoute)
        {
            if (!login && !"/member/privacy".equals(url)
                    && new MemberSessions(memberRedis).resolve(authorization) == null)
                return unauthorizedResponse(exchange, "请重新登录小程序");
            removeHeader(mutate, SecurityConstants.FROM_SOURCE);
            removeHeader(mutate, SecurityConstants.USER_KEY);
            removeHeader(mutate, SecurityConstants.DETAILS_USER_ID);
            removeHeader(mutate, SecurityConstants.DETAILS_USERNAME);
            return chain.filter(exchange.mutate().request(mutate.build()).build());
        }
        if (url.startsWith("/member/") || url.startsWith("/file/member/")
                || (authorization != null && authorization.startsWith("Bearer mp_")))
            return unauthorizedResponse(exchange, "会员凭证或路径不匹配");
        // 查询仅接受无文件的工具白名单。文件读写在上方经过会员鉴权。
        boolean toolQuery = HttpMethod.POST.equals(request.getMethod()) && "/file/tools/query".equals(url);
        if (toolQuery || (HttpMethod.GET.equals(request.getMethod())
                && (url.matches("/file/public/(preview|download)/[1-9][0-9]*")
                    || url.matches("/file/tools/(health|calendar/[0-9]{4}/[0-9]{1,2})"))))
        {
            removeHeader(mutate, SecurityConstants.FROM_SOURCE);
            removeHeader(mutate, SecurityConstants.USER_KEY);
            removeHeader(mutate, SecurityConstants.DETAILS_USER_ID);
            removeHeader(mutate, SecurityConstants.DETAILS_USERNAME);
            removeHeader(mutate, SecurityConstants.AUTHORIZATION_HEADER);
            return chain.filter(exchange.mutate().request(mutate.build()).build());
        }
        if (url.startsWith("/file/tools/"))
            return unauthorizedResponse(exchange, "工具路径或请求方式不匹配");
        // 跳过不需要验证的路径
        if (StringUtils.matches(url, ignoreWhite.getWhites()))
        {
            return chain.filter(exchange);
        }
        String token = getToken(request);
        if (StringUtils.isEmpty(token))
        {
            return unauthorizedResponse(exchange, "令牌不能为空");
        }
        Claims claims;
        try
        {
            claims = JwtUtils.parseToken(token);
        }
        catch (io.jsonwebtoken.JwtException | IllegalArgumentException ex)
        {
            return unauthorizedResponse(exchange, "令牌无效");
        }
        if (claims == null)
        {
            return unauthorizedResponse(exchange, "令牌已过期或验证不正确！");
        }
        String userkey = JwtUtils.getUserKey(claims);
        boolean islogin = redisService.hasKey(getTokenKey(userkey));
        if (!islogin)
        {
            return unauthorizedResponse(exchange, "登录状态已过期");
        }
        String userid = JwtUtils.getUserId(claims);
        String username = JwtUtils.getUserName(claims);
        if (StringUtils.isEmpty(userid) || StringUtils.isEmpty(username))
        {
            return unauthorizedResponse(exchange, "令牌验证失败");
        }

        // 设置用户信息到请求
        addHeader(mutate, SecurityConstants.USER_KEY, userkey);
        addHeader(mutate, SecurityConstants.DETAILS_USER_ID, userid);
        addHeader(mutate, SecurityConstants.DETAILS_USERNAME, username);
        // 内部请求来源参数清除
        removeHeader(mutate, SecurityConstants.FROM_SOURCE);
        return chain.filter(exchange.mutate().request(mutate.build()).build());
    }

    private void addHeader(ServerHttpRequest.Builder mutate, String name, Object value)
    {
        if (value == null)
        {
            return;
        }
        String valueStr = value.toString();
        String valueEncode = ServletUtils.urlEncode(valueStr);
        mutate.header(name, valueEncode);
    }

    private void removeHeader(ServerHttpRequest.Builder mutate, String name)
    {
        mutate.headers(httpHeaders -> httpHeaders.remove(name)).build();
    }

    private Mono<Void> unauthorizedResponse(ServerWebExchange exchange, String msg)
    {
        log.error("[鉴权异常处理]请求路径:{},错误信息:{}", exchange.getRequest().getPath(), msg);
        return ServletUtils.webFluxResponseWriter(exchange.getResponse(), msg, HttpStatus.UNAUTHORIZED);
    }

    /**
     * 获取缓存key
     */
    private String getTokenKey(String token)
    {
        return CacheConstants.LOGIN_TOKEN_KEY + token;
    }

    /**
     * 获取请求token
     */
    private String getToken(ServerHttpRequest request)
    {
        String token = request.getHeaders().getFirst(SecurityConstants.AUTHORIZATION_HEADER);
        // 如果前端设置了令牌前缀，则裁剪掉前缀
        if (StringUtils.isNotEmpty(token) && token.startsWith(TokenConstants.PREFIX))
        {
            token = token.replaceFirst(TokenConstants.PREFIX, StringUtils.EMPTY);
        }
        return token;
    }

    @Override
    public int getOrder()
    {
        return -200;
    }
}
