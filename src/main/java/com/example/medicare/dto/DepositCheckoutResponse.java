package com.example.medicare.dto;

import java.time.Instant;

public record DepositCheckoutResponse(Long appointmentId, String transactionReference, String checkoutUrl,
                                      long amountVnd, Instant expiresAt, Instant serverTime) {}
