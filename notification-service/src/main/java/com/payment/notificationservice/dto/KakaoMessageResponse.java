package com.payment.notificationservice.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record KakaoMessageResponse(
    @JsonProperty("result_code") int resultCode,
    @JsonProperty("successful_receiver_uuids") List<String> successfulReceiverUuids
) {}
