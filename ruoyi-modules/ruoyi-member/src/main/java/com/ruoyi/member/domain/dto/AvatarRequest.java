package com.ruoyi.member.domain.dto;

import jakarta.validation.constraints.Positive;

public record AvatarRequest(@Positive long fileId) {}
