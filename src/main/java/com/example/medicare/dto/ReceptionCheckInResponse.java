package com.example.medicare.dto;

import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.service.ClinicalRegistrationService;

import java.time.Instant;

public record ReceptionCheckInResponse(
        Long appointmentId,
        Long visitId,
        Long queueTicketId,
        int queueNumber,
        AppointmentStatus appointmentStatus,
        Instant checkedInAt
) {
    public static ReceptionCheckInResponse of(Long appointmentId,
                                              ClinicalRegistrationService.Registration registration) {
        return new ReceptionCheckInResponse(appointmentId, registration.visitId(),
                registration.ticketId(), registration.queueNumber(),
                AppointmentStatus.ARRIVED, registration.checkedInAt());
    }
}
