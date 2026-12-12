package com.ruoyi.member.domain.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

public record MemberLoginResult(@JsonProperty("access_token") String accessToken,
                                @JsonProperty("expires_in") long expiresIn, MemberProfile user) {}
