package com.example.medicare.controller;
import com.example.medicare.dto.*;
import com.example.medicare.service.PasswordResetService;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import com.example.medicare.security.PasswordResetRateLimiter;
import com.example.medicare.security.PasswordResetRateLimiter.Action;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class PasswordResetController {
    private final PasswordResetService passwordResetService;
    private final PasswordResetRateLimiter rateLimiter;
    @PostMapping("/forgot-password")
    public PasswordResetResponse forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest servletRequest
    ) {
        rateLimiter.check(
                Action.FORGOT,
                request.email(),
                servletRequest.getRemoteAddr()
        );
        return passwordResetService.forgotPassword(request);
    }
    @PostMapping("/verify-otp")
    public VerifyOtpResponse verifyOtp(
            @Valid @RequestBody VerifyOtpRequest request,
            HttpServletRequest servletRequest
    ) {
        rateLimiter.check(
                Action.VERIFY,
                request.email(),
                servletRequest.getRemoteAddr()
        );
        return passwordResetService.verifyOtp(request);
    }
    @PostMapping("/reset-password")
    public PasswordResetResponse resetPassword(
            @Valid @RequestBody ResetPasswordRequest request,
            HttpServletRequest servletRequest
    ) {
        rateLimiter.check(
                Action.RESET,
                request.email(),
                servletRequest.getRemoteAddr()
        );
        return passwordResetService.resetPassword(request);
    }
}
