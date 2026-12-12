package com.example.medicare.service;

import com.example.medicare.config.BookingProperties;
import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.AppointmentStatusHistory;
import com.example.medicare.entity.Slot;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.repository.AppointmentRepository;
import com.example.medicare.repository.AppointmentStatusHistoryRepository;
import com.example.medicare.repository.SlotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * A separate Spring bean is essential: the REQUIRES_NEW proxy must be invoked
 * from outside AppointmentService, not through a same-class self-call.
 */
@Service
@RequiredArgsConstructor
public class AppointmentExpiryProcessor {

    private final AppointmentRepository apptRepo;
    private final AppointmentStatusHistoryRepository historyRepo;
    private final SlotRepository slotRepo;
    private final BookingProperties props;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean expireIfOverdue(Long appointmentId) {
        // This lock is shared with confirm, cancel, reject and reschedule.
        Optional<Appointment> found = apptRepo.findByIdForUpdate(appointmentId);
        if (found.isEmpty()) {
            return false;
        }
        Appointment a = found.get();
        // Re-evaluate state and time AFTER the lock was acquired.
        if (a.getStatus() != AppointmentStatus.PENDING ||
                a.getExpiresAt() == null || a.getExpiresAt().isAfter(Instant.now())) {
            return false;
        }

        a.setStatus(AppointmentStatus.EXPIRED);
        historyRepo.save(AppointmentStatusHistory.builder()
                .appointment(a)
                .fromStatus(AppointmentStatus.PENDING)
                .toStatus(AppointmentStatus.EXPIRED)
                .note("Háº¿t háº¡n xÃ¡c nháº­n")
                .build());

        Slot slot = a.getSlot();
        if (slot != null && slot.getStatus() == SlotStatus.BOOKED) {
            LocalDateTime start = LocalDateTime.of(slot.getSlotDate(), slot.getStartTime());
            boolean bookableAgain = !LocalDateTime.now()
                    .plusHours(props.getMinAdvanceHours()).isAfter(start);
            slot.setStatus(bookableAgain ? SlotStatus.AVAILABLE : SlotStatus.BLOCKED);
            slotRepo.save(slot);
        }
        apptRepo.save(a);
        return true;
    }
}
