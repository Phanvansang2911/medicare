package com.example.medicare.dto;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
public record VerifyOtpRequest(
        @NotBlank(message = "Email is required")
        @Email(message = "Invalid email")
        @Size(max = 255)
        String email,
        @NotBlank(message = "OTP is required")
        @Pattern(
                regexp = "[0-9]{6}",
                message = "OTP must contain 6 digits"
        )
        String otp
) {
}
