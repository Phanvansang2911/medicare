package com.example.medicare.service;
import com.example.medicare.dto.*;
import com.example.medicare.entity.PasswordResetOtp;
import com.example.medicare.entity.User;
import com.example.medicare.enums.Role;
import com.example.medicare.enums.UserStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.PasswordResetOtpRepository;
import com.example.medicare.repository.UserRepository;
import com.example.medicare.security.PasswordResetOtpHasher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {
    private static final String EMAIL =
            "patient@example.com";
    private static final String OLD_PASSWORD =
            "OldPassword123!";
    private static final String NEW_PASSWORD =
            "NewPassword456!";
    private static final String OTP = "083621";
    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordResetOtpRepository otpRepository;
    @Mock
    private PasswordResetMailSender passwordResetMailSender;
    @Mock
    private TransactionTemplate transactionTemplate;
    @Spy
    private PasswordEncoder passwordEncoder =
            new BCryptPasswordEncoder(4);
    @Spy
    private PasswordResetOtpHasher otpHasher =
            new PasswordResetOtpHasher(
                    Base64.getEncoder()
                            .encodeToString(new byte[32])
            );
    @InjectMocks
    private PasswordResetService service;
    private User user;
    private final AtomicReference<PasswordResetOtp> stored =
            new AtomicReference<>();
    @BeforeEach
    void setUp() {
        user = User.builder()
                .id(1L)
                .email(EMAIL)
                .fullName("Test Patient")
                .passwordHash(
                        passwordEncoder.encode(OLD_PASSWORD)
                )
                .role(Role.PATIENT)
                .status(UserStatus.ACTIVE)
                .tokenVersion(0L)
                .build();
        lenient().when(
                transactionTemplate.execute(any())
        ).thenAnswer(invocation -> {
            TransactionCallback<?> callback =
                    invocation.getArgument(0);
            return callback.doInTransaction(
                    mock(TransactionStatus.class)
            );
        });
        lenient().when(
                userRepository.findByEmailForUpdate(EMAIL)
        ).thenReturn(Optional.of(user));
        lenient().when(
                otpRepository.findByUserIdForUpdate(1L)
        ).thenAnswer(invocation ->
                Optional.ofNullable(stored.get())
        );
        lenient().when(
                otpRepository.save(any(PasswordResetOtp.class))
        ).thenAnswer(invocation -> {
            PasswordResetOtp record =
                    invocation.getArgument(0);
            stored.set(record);
            return record;
        });
    }
    private PasswordResetOtp prepareOtp() {
        Instant now = Instant.now()
                .truncatedTo(
                        java.time.temporal.ChronoUnit.MICROS
                );
        PasswordResetOtp record =
                PasswordResetOtp.builder()
                        .user(user)
                        .otpHash(
                                otpHasher.hash(
                                        user.getId(),
                                        now,
                                        OTP
                                )
                        )
                        .createdAt(now)
                        .expiresAt(now.plusSeconds(300))
                        .attempts(0)
                        .used(false)
                        .resetTokenUsed(false)
                        .build();
        stored.set(record);
        return record;
    }
    private String issueResetToken() {
        prepareOtp();
        VerifyOtpResponse response =
                service.verifyOtp(
                        new VerifyOtpRequest(EMAIL, OTP)
                );
        return response.resetToken();
    }
    private ResetPasswordRequest resetRequest(
            String token
    ) {
        return new ResetPasswordRequest(
                EMAIL,
                token,
                NEW_PASSWORD,
                NEW_PASSWORD
        );
    }
    @Test
    void validEmailCreatesOtpAndSendsMail() {
        service.forgotPassword(
                new ForgotPasswordRequest(EMAIL)
        );
        ArgumentCaptor<String> otpCaptor =
                ArgumentCaptor.forClass(String.class);
        verify(passwordResetMailSender).send(
                eq(EMAIL),
                otpCaptor.capture()
        );
        String generatedOtp = otpCaptor.getValue();
        assertTrue(generatedOtp.matches("[0-9]{6}"));
        PasswordResetOtp record = stored.get();
        assertNotNull(record);
        assertFalse(record.isUsed());
        assertEquals(0, record.getAttempts());
        assertTrue(
                otpHasher.matches(
                        user.getId(),
                        record.getCreatedAt(),
                        generatedOtp,
                        record.getOtpHash()
                )
        );
        assertNotEquals(
                generatedOtp,
                record.getOtpHash()
        );
    }
    @Test
    void unknownEmailReturnsGenericResponse() {
        String existingMessage =
                service.forgotPassword(
                        new ForgotPasswordRequest(EMAIL)
                ).message();
        clearInvocations(passwordResetMailSender);
        String unknownMessage =
                service.forgotPassword(
                        new ForgotPasswordRequest(
                                "unknown@example.com"
                        )
                ).message();
        assertEquals(existingMessage, unknownMessage);
        verifyNoInteractions(passwordResetMailSender);
    }
    @Test
    void lockedAccountCannotRequestOtp() {
        user.setStatus(UserStatus.LOCKED);
        service.forgotPassword(
                new ForgotPasswordRequest(EMAIL)
        );
        assertNull(stored.get());
        verifyNoInteractions(passwordResetMailSender);
    }
    @Test
    void googleAccountCannotRequestOtp() {
        user.setGoogleSub("test-google-sub");
        service.forgotPassword(
                new ForgotPasswordRequest(EMAIL)
        );
        assertNull(stored.get());
        verifyNoInteractions(passwordResetMailSender);
    }
    @Test
    void resendWithinCooldownIsIgnored() {
        service.forgotPassword(
                new ForgotPasswordRequest(EMAIL)
        );
        String firstHash = stored.get().getOtpHash();
        service.forgotPassword(
                new ForgotPasswordRequest(EMAIL)
        );
        assertEquals(
                firstHash,
                stored.get().getOtpHash()
        );
        verify(passwordResetMailSender, times(1))
                .send(eq(EMAIL), anyString());
    }
    @Test
    void wrongOtpIncreasesAttempts() {
        PasswordResetOtp record = prepareOtp();
        assertThrows(
                BusinessException.class,
                () -> service.verifyOtp(
                        new VerifyOtpRequest(
                                EMAIL,
                                "999999"
                        )
                )
        );
        assertEquals(1, record.getAttempts());
        assertFalse(record.isUsed());
        verify(otpRepository).save(record);
    }
    @Test
    void expiredOtpIsRejected() {
        PasswordResetOtp record = prepareOtp();
        record.setExpiresAt(
                Instant.now().minusSeconds(1)
        );
        assertThrows(
                BusinessException.class,
                () -> service.verifyOtp(
                        new VerifyOtpRequest(EMAIL, OTP)
                )
        );
        assertFalse(record.isUsed());
    }
    @Test
    void exhaustedOtpAttemptsAreRejected() {
        PasswordResetOtp record = prepareOtp();
        record.setAttempts(5);
        assertThrows(
                BusinessException.class,
                () -> service.verifyOtp(
                        new VerifyOtpRequest(EMAIL, OTP)
                )
        );
        assertFalse(record.isUsed());
    }
    @Test
    void correctOtpIssuesResetToken() {
        PasswordResetOtp record = prepareOtp();
        VerifyOtpResponse response =
                service.verifyOtp(
                        new VerifyOtpRequest(EMAIL, OTP)
                );
        assertNotNull(response.resetToken());
        assertTrue(
                response.resetToken()
                        .matches("[A-Za-z0-9_-]{43}")
        );
        assertTrue(record.isUsed());
        assertFalse(record.isResetTokenUsed());
        assertTrue(
                passwordEncoder.matches(
                        response.resetToken(),
                        record.getResetTokenHash()
                )
        );
        assertTrue(
                record.getResetTokenExpiresAt()
                        .isAfter(Instant.now())
        );
    }
    @Test
    void otpCannotBeUsedTwice() {
        issueResetToken();
        assertThrows(
                BusinessException.class,
                () -> service.verifyOtp(
                        new VerifyOtpRequest(EMAIL, OTP)
                )
        );
    }
    @Test
    void invalidResetTokenIsRejected() {
        String validToken = issueResetToken();
        String wrongToken =
                (validToken.startsWith("A") ? "B" : "A")
                        + validToken.substring(1);
        assertThrows(
                BusinessException.class,
                () -> service.resetPassword(
                        resetRequest(wrongToken)
                )
        );
        assertTrue(
                passwordEncoder.matches(
                        OLD_PASSWORD,
                        user.getPasswordHash()
                )
        );
        assertEquals(0L, user.getTokenVersion());
    }
    @Test
    void expiredResetTokenIsRejected() {
        String token = issueResetToken();
        stored.get().setResetTokenExpiresAt(
                Instant.now().minusSeconds(1)
        );
        assertThrows(
                BusinessException.class,
                () -> service.resetPassword(
                        resetRequest(token)
                )
        );
        assertEquals(0L, user.getTokenVersion());
    }
    @Test
    void passwordConfirmationMustMatch() {
        String token = issueResetToken();
        assertThrows(
                BusinessException.class,
                () -> service.resetPassword(
                        new ResetPasswordRequest(
                                EMAIL,
                                token,
                                NEW_PASSWORD,
                                "DifferentPassword789!"
                        )
                )
        );
        assertFalse(stored.get().isResetTokenUsed());
        assertEquals(0L, user.getTokenVersion());
    }
    @Test
    void resetPasswordUpdatesHashAndTokenVersion() {
        String token = issueResetToken();
        service.resetPassword(
                resetRequest(token)
        );
        assertTrue(
                passwordEncoder.matches(
                        NEW_PASSWORD,
                        user.getPasswordHash()
                )
        );
        assertFalse(
                passwordEncoder.matches(
                        OLD_PASSWORD,
                        user.getPasswordHash()
                )
        );
        assertEquals(1L, user.getTokenVersion());
        assertTrue(stored.get().isResetTokenUsed());
        assertNull(stored.get().getResetTokenHash());
        verify(userRepository).save(user);
    }
    @Test
    void resetTokenCannotBeUsedTwice() {
        String token = issueResetToken();
        service.resetPassword(
                resetRequest(token)
        );
        assertThrows(
                BusinessException.class,
                () -> service.resetPassword(
                        resetRequest(token)
                )
        );
        assertEquals(1L, user.getTokenVersion());
        verify(userRepository, times(1)).save(user);
    }
}