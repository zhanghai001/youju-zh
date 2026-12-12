package com.ruoyi.member.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PhoneRequest(@NotBlank @Size(max = 256) String code) {}
