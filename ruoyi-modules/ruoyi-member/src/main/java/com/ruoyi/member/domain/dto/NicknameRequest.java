package com.ruoyi.member.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;

public record NicknameRequest(@NotBlank @Size(max = 32) @Pattern(regexp = "[^<>\\p{Cntrl}]+") String nickname) {}
