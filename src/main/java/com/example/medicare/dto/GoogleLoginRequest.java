package com.example.medicare.dto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
public record GoogleLoginRequest(
        @NotBlank
        @Size(max = 10000)
        String idToken,
        @NotBlank
        @Size(min = 43, max = 43)
        String proof
) {}