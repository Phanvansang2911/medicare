package com.example.medicare.service;

import com.example.medicare.config.BookingProperties;
import com.example.medicare.entity.Doctor;
import com.example.medicare.entity.DoctorSchedule;
import com.example.medicare.entity.ScheduleException;
import com.example.medicare.entity.Slot;
import com.example.medicare.enums.ScheduleExceptionType;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.repository.DoctorRepository;
import com.example.medicare.repository.DoctorScheduleRepository;
import com.example.medicare.repository.ScheduleExceptionRepository;
import com.example.medicare.repository.SlotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SlotGenerationServiceTest {
    @Mock DoctorRepository doctorRepo;
    @Mock DoctorScheduleRepository scheduleRepo;
    @Mock ScheduleExceptionRepository exceptionRepo;
    @Mock SlotRepository slotRepo;

    SlotGenerationService service;
    Doctor doctor;
    LocalDate date;

    @BeforeEach
    void setUp() {
        service = new SlotGenerationService(doctorRepo, scheduleRepo, exceptionRepo,
                slotRepo, new BookingProperties());
        doctor = mock(Doctor.class);
        lenient().when(doctor.getId()).thenReturn(7L);
        date = LocalDate.now().plusDays(7);
    }

    private DoctorSchedule regularShift(LocalTime start, LocalTime end) {
        return DoctorSchedule.builder().doctor(doctor)
                .dayOfWeek((short) date.getDayOfWeek().getValue())
                .effectiveFrom(date.minusDays(1)).startTime(start).endTime(end)
                .active(true).build();
    }

    private Slot existing(LocalTime start, LocalTime end, SlotStatus status) {
        return Slot.builder().id(9L).doctor(doctor).slotDate(date)
                .startTime(start).endTime(end).status(status).build();
    }

    @Test
    void createsTwoSlotsForOneHourShift() {
        when(scheduleRepo.findByDoctorIdAndActiveTrue(7L))
                .thenReturn(List.of(regularShift(LocalTime.of(8, 0), LocalTime.of(9, 0))));
        when(exceptionRepo.findByDoctorIdAndDateBetween(7L, date, date)).thenReturn(List.of());
        when(slotRepo.findByDoctorIdAndSlotDateForUpdate(7L, date)).thenReturn(List.of());

        assertEquals(2, service.generateForDoctor(doctor, date, date));
        verify(slotRepo, times(2)).save(any(Slot.class));
    }

    @Test
    void countsSlotsCreatedByExtraShift() {
        ScheduleException extra = ScheduleException.builder().doctor(doctor).date(date)
                .type(ScheduleExceptionType.EXTRA_SHIFT)
                .startTime(LocalTime.of(14, 0)).endTime(LocalTime.of(15, 0)).build();
        when(scheduleRepo.findByDoctorIdAndActiveTrue(7L)).thenReturn(List.of());
        when(exceptionRepo.findByDoctorIdAndDateBetween(7L, date, date)).thenReturn(List.of(extra));
        when(slotRepo.findByDoctorIdAndSlotDateForUpdate(7L, date)).thenReturn(List.of());

        assertEquals(2, service.generateForDoctor(doctor, date, date));
        verify(slotRepo, times(2)).save(any(Slot.class));
    }

    @Test
    void dayOffBlocksAvailableSlotButPreservesBooked() {
        ScheduleException dayOff = ScheduleException.builder().doctor(doctor).date(date)
                .type(ScheduleExceptionType.DAY_OFF).build();
        Slot available = existing(LocalTime.of(8, 0), LocalTime.of(8, 30), SlotStatus.AVAILABLE);
        Slot booked = existing(LocalTime.of(8, 30), LocalTime.of(9, 0), SlotStatus.BOOKED);
        booked.setId(10L);
        when(scheduleRepo.findByDoctorIdAndActiveTrue(7L)).thenReturn(List.of());
        when(exceptionRepo.findByDoctorIdAndDateBetween(7L, date, date)).thenReturn(List.of(dayOff));
        when(slotRepo.findByDoctorIdAndSlotDateForUpdate(7L, date)).thenReturn(List.of(available, booked));

        assertEquals(0, service.generateForDoctor(doctor, date, date));
        assertEquals(SlotStatus.BLOCKED, available.getStatus());
        assertEquals(SlotStatus.BOOKED, booked.getStatus());
        verify(slotRepo).save(same(available));
        verify(slotRepo, never()).delete(any(Slot.class));
    }

    @Test
    void obsoleteAvailableSlotIsBlockedNotDeleted() {
        Slot obsolete = existing(LocalTime.of(8, 0), LocalTime.of(8, 30), SlotStatus.AVAILABLE);
        when(scheduleRepo.findByDoctorIdAndActiveTrue(7L)).thenReturn(List.of());
        when(exceptionRepo.findByDoctorIdAndDateBetween(7L, date, date)).thenReturn(List.of());
        when(slotRepo.findByDoctorIdAndSlotDateForUpdate(7L, date)).thenReturn(List.of(obsolete));

        service.generateForDoctor(doctor, date, date);
        assertEquals(SlotStatus.BLOCKED, obsolete.getStatus());
        verify(slotRepo).save(same(obsolete));
        verify(slotRepo, never()).delete(any(Slot.class));
    }

    @Test
    void manuallyBlockedSlotIsNotReopened() {
        Slot blocked = existing(LocalTime.of(8, 0), LocalTime.of(8, 30), SlotStatus.BLOCKED);
        when(scheduleRepo.findByDoctorIdAndActiveTrue(7L))
                .thenReturn(List.of(regularShift(LocalTime.of(8, 0), LocalTime.of(8, 30))));
        when(exceptionRepo.findByDoctorIdAndDateBetween(7L, date, date)).thenReturn(List.of());
        when(slotRepo.findByDoctorIdAndSlotDateForUpdate(7L, date)).thenReturn(List.of(blocked));

        assertEquals(0, service.generateForDoctor(doctor, date, date));
        assertEquals(SlotStatus.BLOCKED, blocked.getStatus());
        verify(slotRepo, never()).save(any(Slot.class));
    }

    @Test
    void existingSlotIsNotDuplicated() {
        Slot slot = existing(LocalTime.of(8, 0), LocalTime.of(8, 30), SlotStatus.AVAILABLE);
        when(scheduleRepo.findByDoctorIdAndActiveTrue(7L))
                .thenReturn(List.of(regularShift(LocalTime.of(8, 0), LocalTime.of(8, 30))));
        when(exceptionRepo.findByDoctorIdAndDateBetween(7L, date, date)).thenReturn(List.of());
        when(slotRepo.findByDoctorIdAndSlotDateForUpdate(7L, date)).thenReturn(List.of(slot));

        assertEquals(0, service.generateForDoctor(doctor, date, date));
        verify(slotRepo, never()).save(any(Slot.class));
    }
}
