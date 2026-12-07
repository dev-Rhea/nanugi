package com.payment.authservice.dto;

public record MemberTokenResponse(
    Long memberId,
    String kakaoAccessToken
) {}
