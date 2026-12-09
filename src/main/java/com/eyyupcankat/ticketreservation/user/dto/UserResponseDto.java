package com.eyyupcankat.ticketreservation.user.dto;

import com.eyyupcankat.ticketreservation.payment.enums.SubMerchantType;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Response DTO exposing sanitized user data.
 * Sensitive fields like password are deliberately omitted.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserResponseDto {

    private UUID id;
    private String email;
    private String name;
    private String phoneNumber;
    private Role role;

    @JsonProperty("isVerified")
    private boolean isVerified;

    @JsonProperty("isSuspended")
    private boolean isSuspended;

    private SubMerchantType subMerchantType;
    private String identityMasked;
    private String ibanMasked;

    @JsonProperty("isPayoutFrozen")
    private boolean isPayoutFrozen;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
