package com.ruoyi.gateway.config;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MemberRouteConfig
{
    @Bean
    RouteLocator memberRoutes(RouteLocatorBuilder builder)
    {
        return builder.routes().route("ruoyi-member", route -> route.path("/member/**")
                .filters(filters -> filters.stripPrefix(1)).uri("lb://ruoyi-member")).build();
    }
}
