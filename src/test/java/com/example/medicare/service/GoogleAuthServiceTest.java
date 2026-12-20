package com.example.medicare.service;
import com.example.medicare.dto.GoogleLoginRequest;
import com.example.medicare.entity.Patient;
import com.example.medicare.entity.User;
import com.example.medicare.enums.Role;
import com.example.medicare.enums.UserStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.PatientRepository;
import com.example.medicare.repository.UserRepository;
import com.example.medicare.security.GoogleNonceService;
import com.example.medicare.security.GoogleTokenVerifier;
import com.example.medicare.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class GoogleAuthServiceTest {
    private GoogleTokenVerifier verifier;
    private GoogleNonceService nonceService;
    private UserRepository users;
    private PatientRepository patients;
    private PasswordEncoder encoder;
    private JwtService jwt;
    private GoogleAuthService service;
    private GoogleNonceService.Challenge challenge;
    private GoogleLoginRequest request;
    private static final String EMAIL =
            "patient@example.com";
    private static final String SUBJECT =
            "google-test-subject";
    @BeforeEach
    void setUp() {
        verifier = mock(GoogleTokenVerifier.class);
        nonceService = new GoogleNonceService();
        users = mock(UserRepository.class);
        patients = mock(PatientRepository.class);
        encoder = mock(PasswordEncoder.class);
        jwt = mock(JwtService.class);
        service = new GoogleAuthService(
                verifier,
                nonceService,
                users,
                patients,
                encoder,
                jwt
        );
        challenge = nonceService.issue();
        request = new GoogleLoginRequest(
                "google-token",
                challenge.proof()
        );
        when(verifier.verify("google-token"))
                .thenReturn(
                        new GoogleTokenVerifier.GoogleIdentity(
                                SUBJECT,
                                EMAIL,
                                "Test Patient",
                                challenge.nonce()
                        )
                );
        when(jwt.generateToken(any(User.class)))
                .thenReturn("medicare-jwt");
    }
    private User existingUser(
            Role role,
            UserStatus status
    ) {
        return User.builder()
                .id(100L)
                .email(EMAIL)
                .googleSub(SUBJECT)
                .fullName("Test Patient")
                .passwordHash("encoded")
                .role(role)
                .status(status)
                .build();
    }
    private void prepareExisting(User user) {
        when(users.findByGoogleSub(SUBJECT))
                .thenReturn(Optional.of(user));
        when(patients.findByUserId(user.getId()))
                .thenReturn(Optional.of(
                        Patient.builder().user(user).build()
                ));
    }
    @Test
    void newGoogleAccountCreatesPatient() {
        when(users.findByGoogleSub(SUBJECT))
                .thenReturn(Optional.empty());
        when(users.existsByEmail(EMAIL))
                .thenReturn(false);
        when(encoder.encode(anyString()))
                .thenReturn("encoded-random-password");
        when(users.saveAndFlush(any(User.class)))
                .thenAnswer(invocation -> {
                    User user = invocation.getArgument(0);
                    user.setId(100L);
                    return user;
                });
        var result = service.login(request);
        var userCaptor =
                ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(userCaptor.capture());
        User saved = userCaptor.getValue();
        assertEquals(Role.PATIENT, saved.getRole());
        assertEquals(UserStatus.ACTIVE, saved.getStatus());
        assertEquals(SUBJECT, saved.getGoogleSub());
        assertEquals(EMAIL, saved.getEmail());
        assertEquals(
                "encoded-random-password",
                saved.getPasswordHash()
        );
        var patientCaptor =
                ArgumentCaptor.forClass(Patient.class);
        verify(patients)
                .saveAndFlush(patientCaptor.capture());
        assertSame(
                saved,
                patientCaptor.getValue().getUser()
        );
        assertEquals(
                "medicare-jwt",
                result.accessToken()
        );
    }
    @Test
    void existingGoogleAccountDoesNotCreateDuplicates() {
        prepareExisting(
                existingUser(Role.PATIENT, UserStatus.ACTIVE)
        );
        var result = service.login(request);
        assertEquals("medicare-jwt", result.accessToken());
        verify(users, never())
                .saveAndFlush(any(User.class));
        verify(patients, never())
                .saveAndFlush(any(Patient.class));
    }
    @Test
    void duplicatePasswordEmailIsRejected() {
        when(users.findByGoogleSub(SUBJECT))
                .thenReturn(Optional.empty());
        when(users.existsByEmail(EMAIL))
                .thenReturn(true);
        assertThrows(
                BusinessException.class,
                () -> service.login(request)
        );
        verify(users, never())
                .saveAndFlush(any(User.class));
        verifyNoInteractions(patients);
        verify(jwt, never()).generateToken(any(User.class));
    }
    @Test
    void lockedAccountIsRejected() {
        prepareExisting(
                existingUser(Role.PATIENT, UserStatus.LOCKED)
        );
        assertThrows(
                BusinessException.class,
                () -> service.login(request)
        );
        verify(jwt, never()).generateToken(any(User.class));
    }
    @Test
    void privilegedAccountIsRejected() {
        prepareExisting(
                existingUser(Role.ADMIN, UserStatus.ACTIVE)
        );
        assertThrows(
                BusinessException.class,
                () -> service.login(request)
        );
        verify(jwt, never()).generateToken(any(User.class));
    }
    @Test
    void changedGoogleEmailIsRejected() {
        User user = existingUser(
                Role.PATIENT,
                UserStatus.ACTIVE
        );
        user.setEmail("different@example.com");
        prepareExisting(user);
        assertThrows(
                BusinessException.class,
                () -> service.login(request)
        );
        verify(jwt, never()).generateToken(any(User.class));
    }
    @Test
    void missingPatientProfileIsRejected() {
        User user = existingUser(
                Role.PATIENT,
                UserStatus.ACTIVE
        );
        when(users.findByGoogleSub(SUBJECT))
                .thenReturn(Optional.of(user));
        when(patients.findByUserId(user.getId()))
                .thenReturn(Optional.empty());
        assertThrows(
                BusinessException.class,
                () -> service.login(request)
        );
        verify(jwt, never()).generateToken(any(User.class));
    }
    @Test
    void replayDoesNotIssueSecondJwt() {
        prepareExisting(
                existingUser(Role.PATIENT, UserStatus.ACTIVE)
        );
        service.login(request);
        assertThrows(
                BusinessException.class,
                () -> service.login(request)
        );
        verify(jwt, times(1))
                .generateToken(any(User.class));
    }
    @Test
    void wrongProofDoesNotAccessDatabase() {
        var invalid = new GoogleLoginRequest(
                "google-token",
                nonceService.issue().proof()
        );
        assertThrows(
                BusinessException.class,
                () -> service.login(invalid)
        );
        verifyNoInteractions(users, patients);
        verify(jwt, never()).generateToken(any(User.class));
    }
    @Test
    void invalidGoogleTokenDoesNotAccessDatabase() {
        when(verifier.verify("google-token"))
                .thenThrow(
                        new BusinessException(
                                HttpStatus.UNAUTHORIZED,
                                "Invalid token"
                        )
                );
        assertThrows(
                BusinessException.class,
                () -> service.login(request)
        );
        verifyNoInteractions(users, patients);
        verify(jwt, never()).generateToken(any(User.class));
    }
    @Test
    void accountCreationConflictDoesNotIssueJwt() {
        when(users.findByGoogleSub(SUBJECT))
                .thenReturn(Optional.empty());
        when(users.existsByEmail(EMAIL))
                .thenReturn(false);
        when(encoder.encode(anyString()))
                .thenReturn("encoded");
        when(users.saveAndFlush(any(User.class)))
                .thenThrow(
                        new DataIntegrityViolationException(
                                "Duplicate account"
                        )
                );
        assertThrows(
                BusinessException.class,
                () -> service.login(request)
        );
        verifyNoInteractions(patients);
        verify(jwt, never()).generateToken(any(User.class));
    }
}