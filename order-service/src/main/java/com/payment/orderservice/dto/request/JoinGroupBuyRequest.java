package com.payment.orderservice.dto.request;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class JoinGroupBuyRequest {
    @jakarta.validation.constraints.NotBlank
    private String kakaoUuid;
    @jakarta.validation.constraints.NotBlank
    private String nickname;
}
