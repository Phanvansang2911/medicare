package com.example.medicare.controller;

import com.example.medicare.service.DepositReadService;
import com.example.medicare.service.VnpayPayments;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/deposit-payments")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminDepositController {
    private final DepositReadService deposits;
    private final VnpayPayments payments;

    @GetMapping("/{id}")
    public DepositReadService.AdminDetails details(@PathVariable Long id) {
        return deposits.adminDetails(id);
    }

    @PostMapping("/{id}/reconcile")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public VnpayPayments.ReconciliationQueued reconcile(@PathVariable Long id, @Valid @RequestBody ReconcileRequest request) {
        return payments.schedule(id, request.targetType(), request.targetId());
    }

    public record ReconcileRequest(@NotNull VnpayPayments.ReconciliationTarget targetType,
                                   @NotNull @Positive Long targetId) {}
}
