package com.example.medicare.controller;

import com.example.medicare.dto.AppointmentCreateRequest;
import com.example.medicare.dto.AppointmentResponse;
import com.example.medicare.dto.CancelRequest;
import com.example.medicare.service.AppointmentService;
import com.example.medicare.service.AppointmentHistoryService;
import com.example.medicare.dto.AppointmentHistoryResponse;
import com.example.medicare.service.BookingIdempotencyService;
import com.example.medicare.dto.RescheduleRequest;
import com.example.medicare.dto.DepositQuoteResponse;
import com.example.medicare.dto.DepositDetailsResponse;
import com.example.medicare.service.DepositHoldService;
import com.example.medicare.service.DepositReadService;
import com.example.medicare.dto.DepositCheckoutResponse;
import com.example.medicare.service.VnpayPayments;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/appointments")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PATIENT')")
public class PatientAppointmentController {

    private final AppointmentService service;
    private final AppointmentHistoryService historyService;
    private final BookingIdempotencyService idempotencyService;
    private final DepositHoldService depositHoldService;
    private final DepositReadService depositReadService;
    private final VnpayPayments vnpayPayments;

    @PostMapping("/{id}/deposit/checkout")
    public DepositCheckoutResponse checkout(@PathVariable Long id, HttpServletRequest request) {
        return vnpayPayments.checkout(id, request.getRemoteAddr());
    }

    @GetMapping("/deposit-quote")
    public DepositQuoteResponse depositQuote(@RequestParam Long slotId) {
        return depositHoldService.quote(slotId);
    }

    @GetMapping("/{id}/deposit")
    public DepositDetailsResponse deposit(@PathVariable Long id) {
        return depositReadService.patientDetails(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AppointmentResponse book(@Valid @RequestBody AppointmentCreateRequest req,
                                    @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return idempotencyService.book(req, idempotencyKey);
    }

    @GetMapping("/{id}/history")
    public List<AppointmentHistoryResponse> history(@PathVariable Long id) {
        return historyService.patientHistory(id);
    }

    @GetMapping("/me")
    public Page<AppointmentResponse> myAppointments(@RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "20") int size) {
        return service.myAppointments(page, size);
    }

    @PatchMapping("/{id}/cancel")
    public AppointmentResponse cancel(@PathVariable Long id, @Valid @RequestBody CancelRequest req) {
        return service.cancelByPatient(id, req);
    }
    @PatchMapping("/{id}/reschedule")
    public AppointmentResponse reschedule(@PathVariable Long id, @Valid @RequestBody RescheduleRequest req) {
        return service.rescheduleByPatient(id, req);
    }
}
