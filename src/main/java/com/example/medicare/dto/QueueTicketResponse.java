package com.example.medicare.dto;

import com.example.medicare.entity.QueueTicket;
import com.example.medicare.enums.QueueTicketStatus;
import com.example.medicare.enums.VisitStatus;

import java.time.Instant;
import java.time.LocalDate;

/** Minimal queue DTO. Avoids exposing medical notes, reasons or JPA entities. */
public record QueueTicketResponse(
        Long ticketId,
        Long visitId,
        Long appointmentId,
        Long doctorId,
        String doctorName,
        Long patientId,
        String patientName,
        LocalDate queueDate,
        int queueNumber,
        QueueTicketStatus queueStatus,
        VisitStatus visitStatus,
        Instant checkedInAt
) {
    public static QueueTicketResponse from(QueueTicket ticket) {
        return new QueueTicketResponse(
                ticket.getId(),
                ticket.getVisit().getId(),
                ticket.getVisit().getAppointment().getId(),
                ticket.getDoctor().getId(),
                ticket.getDoctor().getUser().getFullName(),
                ticket.getVisit().getPatient().getId(),
                ticket.getVisit().getPatient().getUser().getFullName(),
                ticket.getQueueDate(),
                ticket.getQueueNumber(),
                ticket.getStatus(),
                ticket.getVisit().getStatus(),
                ticket.getVisit().getCheckedInAt()
        );
    }
}
