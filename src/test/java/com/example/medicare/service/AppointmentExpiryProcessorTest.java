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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AppointmentExpiryProcessorTest {

    private static final long APPOINTMENT_ID = 911L;
    @Mock private AppointmentRepository apptRepo;
    @Mock private AppointmentStatusHistoryRepository historyRepo;
    @Mock private SlotRepository slotRepo;
    @Mock private BookingProperties props;
    @InjectMocks private AppointmentExpiryProcessor processor;

    private Appointment appointment;
    private Slot slot;

    @BeforeEach
    void setup() {
        slot = Slot.builder()
                .slotDate(LocalDate.now().plusDays(5))
                .startTime(LocalTime.of(10, 0))
                .endTime(LocalTime.of(10, 30))
                .status(SlotStatus.BOOKED).build();
        appointment = Appointment.builder()
                .status(AppointmentStatus.PENDING)
                .expiresAt(Instant.now().minusSeconds(3600))
                .slot(slot).build();
        when(apptRepo.findByIdForUpdate(APPOINTMENT_ID)).thenReturn(Optional.of(appointment));
        when(props.getMinAdvanceHours()).thenReturn(2);
    }

    @Test
    void overduePendingExpiresAndReleasesFutureSlot() {
        assertTrue(processor.expireIfOverdue(APPOINTMENT_ID));
        assertEquals(AppointmentStatus.EXPIRED, appointment.getStatus());
        assertEquals(SlotStatus.AVAILABLE, slot.getStatus());
        verify(apptRepo).findByIdForUpdate(APPOINTMENT_ID);
        verify(historyRepo).save(any(AppointmentStatusHistory.class));
        verify(slotRepo).save(slot);
        verify(apptRepo).save(appointment);
    }

    @Test
    void confirmedAppointmentIsNeverExpiredByStaleCandidate() {
        appointment.setStatus(AppointmentStatus.CONFIRMED);
        assertFalse(processor.expireIfOverdue(APPOINTMENT_ID));
        assertEquals(SlotStatus.BOOKED, slot.getStatus());
        verify(historyRepo, never()).save(any());
        verify(slotRepo, never()).save(any());
    }

    @Test
    void stillPendingButNotYetDueIsSkipped() {
        appointment.setExpiresAt(Instant.now().plusSeconds(3600));
        assertFalse(processor.expireIfOverdue(APPOINTMENT_ID));
        assertEquals(AppointmentStatus.PENDING, appointment.getStatus());
        verify(historyRepo, never()).save(any());
    }

    @Test
    void nullExpiryIsSkipped() {
        appointment.setExpiresAt(null);
        assertFalse(processor.expireIfOverdue(APPOINTMENT_ID));
        verify(apptRepo, never()).save(any());
    }

    @Test
    void expiredBookingInsideCutoffBlocksOldSlot() {
        slot.setSlotDate(LocalDate.now());
        slot.setStartTime(LocalTime.now().plusMinutes(15));
        assertTrue(processor.expireIfOverdue(APPOINTMENT_ID));
        assertEquals(SlotStatus.BLOCKED, slot.getStatus());
    }

    @Test
    void nonExistingAppointmentIsSkipped() {
        when(apptRepo.findByIdForUpdate(APPOINTMENT_ID)).thenReturn(Optional.empty());
        assertFalse(processor.expireIfOverdue(APPOINTMENT_ID));
        verify(historyRepo, never()).save(any());
        verify(slotRepo, never()).save(any());
    }

    @Test
    void repeatedProcessingIsIdempotent() {
        assertTrue(processor.expireIfOverdue(APPOINTMENT_ID));
        assertFalse(processor.expireIfOverdue(APPOINTMENT_ID));
        verify(historyRepo, times(1)).save(any(AppointmentStatusHistory.class));
        verify(apptRepo, times(1)).save(appointment);
    }
}
