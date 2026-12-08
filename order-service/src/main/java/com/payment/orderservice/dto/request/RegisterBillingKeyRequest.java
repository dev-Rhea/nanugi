package com.payment.orderservice.dto.request;
import jakarta.validation.constraints.*;
import lombok.*;
@Getter @NoArgsConstructor
public class RegisterBillingKeyRequest {
    @NotBlank private String authKey;
    @NotBlank @Size(min=22,max=255) private String customerKey;
}
