package com.example.medicare.dto;

import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.QueueTicket;
import com.example.medicare.entity.Visit;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.QueueTicketStatus;
import com.example.medicare.enums.VisitStatus;
import java.time.Instant;

/** Doctor-scoped response. No JPA entities or patient medical history serialized. */
public record DoctorVisitResponse(
        Long visitId,
        Long appointmentId,
        Long queueTicketId,
        int queueNumber,
        Long doctorId,
        Long patientId,
        String patientName,
        VisitStatus visitStatus,
        QueueTicketStatus queueStatus,
        AppointmentStatus appointmentStatus,
        Instant startedAt,
        Instant completedAt,
        String doctorNote
) {
    public static DoctorVisitResponse from(Visit visit, QueueTicket ticket, Appointment appointment) {
        return new DoctorVisitResponse(
                visit.getId(), appointment.getId(), ticket.getId(), ticket.getQueueNumber(),
                visit.getDoctor().getId(), visit.getPatient().getId(),
                visit.getPatient().getUser().getFullName(),
                visit.getStatus(), ticket.getStatus(), appointment.getStatus(),
                visit.getStartedAt(), visit.getCompletedAt(), visit.getDoctorNote());
    }
}
