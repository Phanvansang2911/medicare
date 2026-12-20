package com.example.medicare.service;
import com.example.medicare.dto.AuthResponse;
import com.example.medicare.dto.GoogleLoginRequest;
import com.example.medicare.dto.UserResponse;
import com.example.medicare.entity.Patient;
import com.example.medicare.entity.User;
import com.example.medicare.enums.Role;
import com.example.medicare.enums.UserStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.PatientRepository;
import com.example.medicare.repository.UserRepository;
import com.example.medicare.security.GoogleTokenVerifier;
import com.example.medicare.security.GoogleNonceService;
import com.example.medicare.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.security.SecureRandom;
import java.util.Base64;
@Service
@RequiredArgsConstructor
public class GoogleAuthService {
    private final GoogleTokenVerifier googleTokenVerifier;
    private final GoogleNonceService googleNonceService;
    private final UserRepository userRepository;
    private final PatientRepository patientRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final SecureRandom secureRandom = new SecureRandom();
    @Transactional
    public AuthResponse login(GoogleLoginRequest request) {
        GoogleTokenVerifier.GoogleIdentity identity =
                googleTokenVerifier.verify(request.idToken());
        googleNonceService.consume(
                identity.nonce(),
                request.proof()
        );
        User user = userRepository
                .findByGoogleSub(identity.subject())
                .orElse(null);
        if (user != null) {
            validateAccount(user);
            if (!user.getEmail().equalsIgnoreCase(identity.email())) {
                throw new BusinessException(
                        HttpStatus.CONFLICT,
                        "Google account email has changed"
                );
            }
            if (patientRepository.findByUserId(user.getId()).isEmpty()) {
                throw new BusinessException(
                        HttpStatus.CONFLICT,
                        "Patient profile is missing"
                );
            }
            return createResponse(user);
        }
        if (userRepository.existsByEmail(identity.email())) {
            throw new BusinessException(
                    HttpStatus.CONFLICT,
                    "Email already registered. Please use password login."
            );
        }
        try {
            user = User.builder()
                    .email(identity.email())
                    .googleSub(identity.subject())
                    .fullName(identity.fullName())
                    .passwordHash(
                            passwordEncoder.encode(randomPassword())
                    )
                    .role(Role.PATIENT)
                    .status(UserStatus.ACTIVE)
                    .build();
            user = userRepository.saveAndFlush(user);
            Patient patient = Patient.builder()
                    .user(user)
                    .build();
            patientRepository.saveAndFlush(patient);
            return createResponse(user);
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(
                    HttpStatus.CONFLICT,
                    "Account creation conflict. Please try again."
            );
        }
    }
    private void validateAccount(User user) {
        if (!user.isEnabled()) {
            throw new BusinessException(
                    HttpStatus.FORBIDDEN,
                    "Account is disabled"
            );
        }
        if (user.getRole() != Role.PATIENT) {
            throw new BusinessException(
                    HttpStatus.FORBIDDEN,
                    "Google Login is available for patients only"
            );
        }
    }
    private String randomPassword() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }
    private AuthResponse createResponse(User user) {
        return new AuthResponse(
                jwtService.generateToken(user),
                "Bearer",
                jwtService.getExpirationSeconds(),
                UserResponse.from(user)
        );
    }
}