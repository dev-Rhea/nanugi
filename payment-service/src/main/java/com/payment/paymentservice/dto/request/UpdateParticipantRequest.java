package com.payment.paymentservice.dto.request;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class UpdateParticipantRequest {

    @jakarta.validation.constraints.NotBlank
    private String nickname;
}
