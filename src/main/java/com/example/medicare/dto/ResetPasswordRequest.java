package com.example.medicare.dto;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
public record ResetPasswordRequest(
        @NotBlank(message = "Email is required")
        @Email(message = "Invalid email")
        @Size(max = 255)
        String email,
        @NotBlank(message = "Reset token is required")
        @Pattern(
                regexp = "[A-Za-z0-9_-]{43}",
                message = "Invalid reset token"
        )
        String resetToken,
        @NotBlank(message = "New password is required")
        @Size(
                min = 8,
                max = 72,
                message = "Password must be 8 to 72 characters"
        )
        String newPassword,
        @NotBlank(message = "Confirm password is required")
        @Size(max = 72)
        String confirmPassword
) {
}
