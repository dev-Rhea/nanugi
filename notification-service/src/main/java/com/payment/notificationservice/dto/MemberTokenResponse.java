package com.payment.notificationservice.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MemberTokenResponse(
    Long memberId,
    String kakaoAccessToken
) {}
