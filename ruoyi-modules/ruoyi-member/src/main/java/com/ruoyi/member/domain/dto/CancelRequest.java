package com.ruoyi.member.domain.dto;

import jakarta.validation.constraints.AssertTrue;

public record CancelRequest(@AssertTrue boolean confirm) {}
