package com.example.medicare.service;

import com.example.medicare.config.BookingProperties;
import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.Slot;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.AppointmentRepository;
import com.example.medicare.repository.DoctorRepository;
import com.example.medicare.repository.SlotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
class AppointmentSlots {
    private final SlotRepository slots;
    private final DoctorRepository doctors;
    private final AppointmentRepository appointments;
    private final BookingProperties booking;

    void lockDestinationDoctor(Long slotId) {
        Long doctorId = slots.findDoctorId(slotId).orElseThrow(AppointmentSlots::slotNotFound);
        doctors.findByIdForBooking(doctorId).orElseThrow(AppointmentSlots::slotNotFound);
    }

    Slot lock(Long slotId) {
        return slots.findByIdForUpdate(slotId).orElseThrow(AppointmentSlots::slotNotFound);
    }

    void requireNoDoctorOverlap(Slot slot, Long exclude) {
        if (appointments.hasDoctorOverlap(slot.getDoctor().getId(), slot.getSlotDate(),
                slot.getStartTime(), slot.getEndTime(), exclude)) {
            throw new BusinessException(HttpStatus.CONFLICT, "SLOT_ALREADY_BOOKED", "Bác sĩ đã có lịch trùng giờ");
        }
    }

    boolean stillOwns(Appointment appointment, Slot slot) {
        return appointment.getSlot().getId().equals(slot.getId())
                && slot.getStatus() == SlotStatus.BOOKED
                && !appointments.hasOtherSlotOwner(slot.getId(), appointment.getId());
    }

    void releaseLocked(Slot slot, Long appointmentId, Instant now) {
        if (slot == null || slot.getStatus() != SlotStatus.BOOKED
                || appointments.hasOtherSlotOwner(slot.getId(), appointmentId)) {
            return;
        }
        boolean bookable = slot.getDoctor().isActive() && !DepositHoldService.slotStart(slot)
                .isBefore(now.plus(booking.getMinAdvanceHours(), ChronoUnit.HOURS));
        slot.setStatus(bookable ? SlotStatus.AVAILABLE : SlotStatus.BLOCKED);
    }

    private static BusinessException slotNotFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy khung giờ");
    }
}
