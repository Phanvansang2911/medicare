package com.example.medicare.dto;

import com.example.medicare.entity.AppointmentStatusHistory;
import com.example.medicare.entity.User;
import com.example.medicare.enums.AppointmentStatus;

import java.time.Instant;

/** Stable API DTO; never serialize User or JPA entities directly. */
public record AppointmentHistoryResponse(
        Long id,
        AppointmentStatus fromStatus,
        AppointmentStatus toStatus,
        Instant changedAt,
        Long actorId,
        String actorName,
        String actorRole,
        String note
) {
    public static AppointmentHistoryResponse from(AppointmentStatusHistory history) {
        User actor = history.getChangedBy();
        return new AppointmentHistoryResponse(
                history.getId(),
                history.getFromStatus(),
                history.getToStatus(),
                history.getChangedAt(),
                actor == null ? null : actor.getId(),
                actor == null ? "Hệ thống" : actor.getFullName(),
                actor == null ? "SYSTEM" : actor.getRole().name(),
                history.getNote()
        );
    }
}