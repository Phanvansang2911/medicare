package com.example.medicare.controller;

import com.example.medicare.dto.CompleteRequest;
import com.example.medicare.dto.DoctorVisitResponse;
import com.example.medicare.service.DoctorVisitWorkflowService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v2/doctor/visits")
@RequiredArgsConstructor
@PreAuthorize("hasRole('DOCTOR')")
public class DoctorVisitController {
    private final DoctorVisitWorkflowService service;

    @PatchMapping("/{visitId}/start")
    public DoctorVisitResponse start(@PathVariable Long visitId) {
        return service.start(visitId);
    }

    @PatchMapping("/{visitId}/complete")
    public DoctorVisitResponse complete(@PathVariable Long visitId, @Valid @RequestBody CompleteRequest request) {
        return service.complete(visitId, request);
    }
}
