package com.payment.paymentservice.dto.request;

import jakarta.validation.constraints.NotBlank;

public record OcrAnalyzeRequest(
    @NotBlank(message = "이미지 URL을 입력해주세요.")
    String imageUrl
) {}
