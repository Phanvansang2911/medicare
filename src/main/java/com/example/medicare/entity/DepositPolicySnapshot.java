package com.example.medicare.entity;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

public record DepositPolicySnapshot(int version, int holdMinutes, int confirmationCutoffMinutes,
                                    int minimumDoctorMinutes, int confirmationTimeoutHours,
                                    int cancelMinHours, int legacyMinAdvanceHours,
                                    int refundPercent, int noShowRefundPercent) {

    public long bookingLeadMinutes() {
        return Math.max(legacyMinAdvanceHours * 60L,
                confirmationCutoffMinutes + (long) minimumDoctorMinutes + holdMinutes);
    }

    public long rescheduleLeadMinutes() {
        return Math.max(legacyMinAdvanceHours * 60L, confirmationCutoffMinutes + minimumDoctorMinutes);
    }

    public Instant confirmBy(Instant acceptedAt, Instant slotStart) {
        Instant timeout = acceptedAt.plus(confirmationTimeoutHours, ChronoUnit.HOURS);
        Instant cutoff = slotStart.minus(confirmationCutoffMinutes, ChronoUnit.MINUTES);
        return timeout.isBefore(cutoff) ? timeout : cutoff;
    }
}
