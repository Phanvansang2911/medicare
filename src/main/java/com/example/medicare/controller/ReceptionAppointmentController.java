package com.example.medicare.controller;

import com.example.medicare.dto.ReceptionAppointmentResponse;
import com.example.medicare.dto.ReceptionCheckInResponse;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.service.ReceptionAppointmentQueryService;
import com.example.medicare.service.ReceptionCheckInService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/** Reception read endpoints only. Check-in is added with Visit/Queue in Sprint 2 Step 2. */
@RestController
@RequestMapping("/api/v2/reception/appointments")
@RequiredArgsConstructor
@PreAuthorize("hasRole('RECEPTIONIST')")
public class ReceptionAppointmentController {
    private final ReceptionAppointmentQueryService queryService;
    private final ReceptionCheckInService checkInService;

    @GetMapping
    public Page<ReceptionAppointmentResponse> list(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) AppointmentStatus status,
            @RequestParam(required = false) Long doctorId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return queryService.findByDate(date, status, doctorId, page, size);
    }

    @GetMapping("/{id}")
    public ReceptionAppointmentResponse detail(@PathVariable Long id) {
        return queryService.getOne(id);
    }
    /** Atomic reception check-in; the service owns locking, Visit and queue allocation. */
    @PatchMapping("/{id}/check-in")
    public ReceptionCheckInResponse checkIn(@PathVariable Long id) {
        return checkInService.checkIn(id);
    }
}
