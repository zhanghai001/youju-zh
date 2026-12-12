package com.ruoyi.member.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotBlank;

public record LoginRequest(@NotBlank @Size(max = 256) String code, boolean agreed, @NotBlank String privacyVersion) {}
