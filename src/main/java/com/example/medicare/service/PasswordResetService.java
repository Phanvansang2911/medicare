package com.example.medicare.service;
import com.example.medicare.dto.*;
import com.example.medicare.entity.PasswordResetOtp;
import com.example.medicare.entity.User;
import com.example.medicare.security.PasswordResetOtpHasher;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.PasswordResetOtpRepository;
import com.example.medicare.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
@Slf4j
@Service
@RequiredArgsConstructor
public class PasswordResetService {
    private static final int OTP_EXPIRATION_SECONDS = 300;
    private static final int RESET_TOKEN_EXPIRATION_SECONDS = 600;
    private static final int RESEND_COOLDOWN_SECONDS = 60;
    private static final int MAX_ATTEMPTS = 5;
    private static final String GENERIC_RESPONSE =
            "If your account is eligible, a verification code will be sent.";
    private final UserRepository userRepository;
    private final PasswordResetOtpRepository otpRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetOtpHasher otpHasher;
    private final PasswordResetMailSender passwordResetMailSender;
    private final TransactionTemplate transactionTemplate;
    private final SecureRandom secureRandom = new SecureRandom();
    public PasswordResetResponse forgotPassword(
            ForgotPasswordRequest request
    ) {
        String email = normalizeEmail(request.email());
        MailPayload payload = transactionTemplate.execute(status -> {
            User user = userRepository
                    .findByEmailForUpdate(email)
                    .orElse(null);
            if (!isEligible(user)) {
                return null;
            }
            Instant now = Instant.now().truncatedTo(
                    java.time.temporal.ChronoUnit.MICROS
            );
            PasswordResetOtp record = otpRepository
                    .findByUserIdForUpdate(user.getId())
                    .orElse(null);
            if (record != null) {
                Instant nextAllowed = record.getCreatedAt()
                        .plusSeconds(RESEND_COOLDOWN_SECONDS);
                if (now.isBefore(nextAllowed)) {
                    return null;
                }
                // Do not reset the attempt limit while the OTP is valid.
                if (record.getAttempts() >= MAX_ATTEMPTS
                        && now.isBefore(record.getExpiresAt())) {
                    return null;
                }
            }
            int preservedAttempts = record != null
                    && now.isBefore(record.getExpiresAt())
                    ? record.getAttempts()
                    : 0;
            String otp = generateOtp();
            if (record == null) {
                record = PasswordResetOtp.builder()
                        .user(user)
                        .build();
            }
            record.setOtpHash(
                    otpHasher.hash(user.getId(), now, otp)
            );
            record.setExpiresAt(
                    now.plusSeconds(OTP_EXPIRATION_SECONDS)
            );
            record.setAttempts(preservedAttempts);
            record.setUsed(false);
            record.setResetTokenHash(null);
            record.setResetTokenExpiresAt(null);
            record.setResetTokenUsed(false);
            record.setCreatedAt(now);
            otpRepository.save(record);
            return new MailPayload(user.getEmail(), otp);
        });
        // Submit only after the database transaction has committed.
        if (payload != null) {
            passwordResetMailSender.send(
                    payload.email(),
                    payload.otp()
            );
        }
        return new PasswordResetResponse(GENERIC_RESPONSE);
    }
    public VerifyOtpResponse verifyOtp(
            VerifyOtpRequest request
    ) {
        String email = normalizeEmail(request.email());
        VerifyOtpResponse response = transactionTemplate.execute(status -> {
            User user = userRepository
                    .findByEmailForUpdate(email)
                    .orElse(null);
            if (!isEligible(user)) {
                return null;
            }
            PasswordResetOtp record = otpRepository
                    .findByUserIdForUpdate(user.getId())
                    .orElse(null);
            Instant now = Instant.now().truncatedTo(
                    java.time.temporal.ChronoUnit.MICROS
            );
            if (record == null
                    || record.isUsed()
                    || !now.isBefore(record.getExpiresAt())
                    || record.getAttempts() >= MAX_ATTEMPTS) {
                return null;
            }
            if (!otpHasher.matches(
                    user.getId(),
                    record.getCreatedAt(),
                    request.otp(),
                    record.getOtpHash()
            )) {
                record.setAttempts(record.getAttempts() + 1);
                otpRepository.save(record);
                // Return instead of throwing here so that
                // the failed attempt is committed.
                return null;
            }
            String resetToken = generateResetToken();
            record.setUsed(true);
            record.setResetTokenHash(
                    passwordEncoder.encode(resetToken)
            );
            record.setResetTokenExpiresAt(
                    now.plusSeconds(RESET_TOKEN_EXPIRATION_SECONDS)
            );
            record.setResetTokenUsed(false);
            otpRepository.save(record);
            return new VerifyOtpResponse(
                    "OTP verified successfully.",
                    resetToken,
                    RESET_TOKEN_EXPIRATION_SECONDS
            );
        });
        // Throw only after the transaction has completed.
        if (response == null) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid or expired verification code."
            );
        }
        return response;
    }
    public PasswordResetResponse resetPassword(
            ResetPasswordRequest request
    ) {
        validateNewPassword(request);
        String email = normalizeEmail(request.email());
        Boolean success = transactionTemplate.execute(status -> {
            User user = userRepository
                    .findByEmailForUpdate(email)
                    .orElse(null);
            if (!isEligible(user)) {
                return false;
            }
            PasswordResetOtp record = otpRepository
                    .findByUserIdForUpdate(user.getId())
                    .orElse(null);
            Instant now = Instant.now().truncatedTo(
                    java.time.temporal.ChronoUnit.MICROS
            );
            if (record == null
                    || !record.isUsed()
                    || record.isResetTokenUsed()
                    || record.getResetTokenHash() == null
                    || record.getResetTokenExpiresAt() == null
                    || !now.isBefore(
                            record.getResetTokenExpiresAt()
                    )) {
                return false;
            }
            if (!passwordEncoder.matches(
                    request.resetToken(),
                    record.getResetTokenHash()
            )) {
                return false;
            }
            user.setPasswordHash(
                    passwordEncoder.encode(request.newPassword())
            );
            user.setTokenVersion(
                    user.getTokenVersion() + 1L
            );
            record.setResetTokenUsed(true);
            record.setResetTokenHash(null);
            record.setResetTokenExpiresAt(null);
            userRepository.save(user);
            otpRepository.save(record);
            return true;
        });
        if (!Boolean.TRUE.equals(success)) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid or expired password reset token."
            );
        }
        return new PasswordResetResponse(
                "Password reset successfully."
        );
    }
    private void validateNewPassword(
            ResetPasswordRequest request
    ) {
        if (!request.newPassword().equals(
                request.confirmPassword()
        )) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "Passwords do not match."
            );
        }
        int byteLength = request.newPassword()
                .getBytes(StandardCharsets.UTF_8)
                .length;
        if (byteLength > 72) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "Password exceeds the maximum byte length."
            );
        }
    }
    private boolean isEligible(User user) {
        if (user == null || !user.isEnabled()) {
            return false;
        }
        // Google accounts continue using Google Login.
        if (user.getGoogleSub() != null) {
            return false;
        }
        // Public password reset is limited to patients and doctors.
        // Admin recovery requires a separate policy.
        String role = user.getRole().name();
        return "PATIENT".equals(role)
                || "DOCTOR".equals(role);
    }
    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
    private String generateOtp() {
        return String.format(
                Locale.ROOT,
                "%06d",
                secureRandom.nextInt(1_000_000)
        );
    }
    private String generateResetToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }
    private record MailPayload(
            String email,
            String otp
    ) {
    }
}
