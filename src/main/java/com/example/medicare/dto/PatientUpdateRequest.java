package com.example.medicare.dto;

import com.example.medicare.enums.Gender;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

// Only fields the patient is allowed to edit. Email, password and medicalNote are excluded.
public record PatientUpdateRequest(
        @NotBlank @Size(max = 255) String fullName,
        @Size(max = 20) String phone,
        @PastOrPresent LocalDate dateOfBirth,
        Gender gender,
        @Size(max = 255) String address
) { }