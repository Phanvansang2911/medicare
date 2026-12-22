package com.example.medicare.dto;
public record VerifyOtpResponse(
        String message,
        String resetToken,
        long expiresIn
) {
}
