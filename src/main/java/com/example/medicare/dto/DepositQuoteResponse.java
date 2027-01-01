package com.example.medicare.dto;

import java.time.Instant;

public record DepositQuoteResponse(Long slotId, boolean required, Long amountVnd, String currency,
                                   Long holdSeconds, Long minimumLeadSeconds, Integer policyVersion,
                                   String quoteVersion, Instant serverTime) {}
