package com.example.medicare.controller;

import com.example.medicare.dto.PatientResponse;
import com.example.medicare.dto.PatientUpdateRequest;
import com.example.medicare.service.PatientService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/patients")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PATIENT')")
public class PatientController {

    private final PatientService patientService;

    @GetMapping("/me")
    public PatientResponse me() {
        return patientService.getMyProfile();
    }

    @PutMapping("/me")
    public PatientResponse updateMe(@Valid @RequestBody PatientUpdateRequest request) {
        return patientService.updateMyProfile(request);
    }
}