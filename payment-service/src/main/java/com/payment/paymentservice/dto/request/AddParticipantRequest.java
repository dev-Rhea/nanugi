package com.payment.paymentservice.dto.request;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class AddParticipantRequest {

    @jakarta.validation.constraints.NotBlank
    private String kakaoUuid;
    @jakarta.validation.constraints.NotBlank
    private String nickname;
}
