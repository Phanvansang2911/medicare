package com.example.medicare.controller;
import com.example.medicare.dto.AuthResponse;
import com.example.medicare.dto.GoogleLoginRequest;
import com.example.medicare.service.GoogleAuthService;
import com.example.medicare.security.GoogleNonceService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class GoogleAuthController {
    private final GoogleAuthService googleAuthService;
    private final GoogleNonceService googleNonceService;
    @PostMapping("/google/nonce")
    public ResponseEntity<GoogleNonceService.Challenge> nonce() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(googleNonceService.issue());
    }
    @PostMapping("/google")
    public AuthResponse login(
            @Valid @RequestBody GoogleLoginRequest request) {
        return googleAuthService.login(request);
    }
}