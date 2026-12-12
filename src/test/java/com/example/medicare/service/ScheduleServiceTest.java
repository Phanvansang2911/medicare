package com.example.medicare.service;

import com.example.medicare.config.BookingProperties;
import com.example.medicare.dto.ScheduleExceptionRequest;
import com.example.medicare.dto.ScheduleRequest;
import com.example.medicare.entity.Doctor;
import com.example.medicare.entity.DoctorSchedule;
import com.example.medicare.entity.ScheduleException;
import com.example.medicare.entity.Slot;
import com.example.medicare.enums.ScheduleExceptionType;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.DoctorScheduleRepository;
import com.example.medicare.repository.ScheduleExceptionRepository;
import com.example.medicare.repository.SlotRepository;
import com.example.medicare.security.CurrentUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ScheduleServiceTest {
    @Mock DoctorScheduleRepository scheduleRepo;
    @Mock ScheduleExceptionRepository exceptionRepo;
    @Mock CurrentUserService currentUser;
    @Mock SlotGenerationService slotGen;
    @Mock SlotRepository slotRepo;

    ScheduleService service;
    Doctor doctor;
    DoctorSchedule shift;
    LocalDate date;

    @BeforeEach
    void setUp() {
        service = new ScheduleService(scheduleRepo, exceptionRepo, currentUser,
                slotGen, slotRepo, new BookingProperties());
        doctor = mock(Doctor.class);
        lenient().when(doctor.getId()).thenReturn(7L);
        date = LocalDate.now().plusDays(7);
        shift = DoctorSchedule.builder().id(4L).doctor(doctor)
                .dayOfWeek((short) date.getDayOfWeek().getValue())
                .effectiveFrom(date.minusDays(1))
                .startTime(LocalTime.of(8, 0)).endTime(LocalTime.of(10, 0))
                .active(true).build();
    }

    private void stubOwnedShift() {
        when(scheduleRepo.findById(4L)).thenReturn(Optional.of(shift));
        when(currentUser.getCurrentDoctor()).thenReturn(doctor);
    }

    private Slot booked() {
        return Slot.builder().id(11L).doctor(doctor).slotDate(date)
                .startTime(LocalTime.of(8, 0)).endTime(LocalTime.of(8, 30))
                .status(SlotStatus.BOOKED).build();
    }

    @Test
    void cannotDeleteShiftWithFutureBooking() {
        stubOwnedShift();
        when(slotRepo.findFutureByDoctorForUpdate(eq(7L), any(LocalDate.class)))
                .thenReturn(List.of(booked()));

        assertThrows(BusinessException.class, () -> service.delete(4L));
        assertTrue(shift.isActive());
        verify(scheduleRepo, never()).save(any(DoctorSchedule.class));
        verifyNoInteractions(slotGen);
    }

    @Test
    void deletingEmptyShiftDeactivatesAndReconciles() {
        stubOwnedShift();
        when(slotRepo.findFutureByDoctorForUpdate(eq(7L), any(LocalDate.class)))
                .thenReturn(List.of());

        service.delete(4L);
        assertFalse(shift.isActive());
        verify(scheduleRepo).save(same(shift));
        verify(slotGen).generateForDoctor(eq(doctor), any(LocalDate.class), any(LocalDate.class));
    }

    @Test
    void cannotUpdateShiftWithFutureBooking() {
        stubOwnedShift();
        when(slotRepo.findFutureByDoctorForUpdate(eq(7L), any(LocalDate.class)))
                .thenReturn(List.of(booked()));
        ScheduleRequest req = new ScheduleRequest(shift.getDayOfWeek(),
                LocalTime.of(9, 0), LocalTime.of(11, 0), date.minusDays(1), null, true);

        assertThrows(BusinessException.class, () -> service.update(4L, req));
        assertEquals(LocalTime.of(8, 0), shift.getStartTime());
        verifyNoInteractions(slotGen);
    }

    @Test
    void invalidTimeRangeIsRejectedBeforeDatabaseAccess() {
        ScheduleRequest req = new ScheduleRequest((short) 1,
                LocalTime.of(10, 0), LocalTime.of(8, 0), date, null, true);

        assertThrows(BusinessException.class, () -> service.add(req));
        verifyNoInteractions(scheduleRepo, slotGen);
    }

    @Test
    void cannotTakeDayOffWithBookedPatients() {
        when(currentUser.getCurrentDoctor()).thenReturn(doctor);
        ScheduleExceptionRequest req = mock(ScheduleExceptionRequest.class);
        when(req.date()).thenReturn(date);
        when(req.type()).thenReturn(ScheduleExceptionType.DAY_OFF);
        when(exceptionRepo.findByDoctorIdAndDateBetween(7L, date, date)).thenReturn(List.of());
        when(slotRepo.findFutureByDoctorForUpdate(eq(7L), any(LocalDate.class)))
                .thenReturn(List.of(booked()));

        assertThrows(BusinessException.class, () -> service.addException(req));
        verify(exceptionRepo, never()).save(any(ScheduleException.class));
        verifyNoInteractions(slotGen);
    }

    @Test
    void dayOffWithoutBookingsIsSavedAndReconciled() {
        when(currentUser.getCurrentDoctor()).thenReturn(doctor);
        ScheduleExceptionRequest req = mock(ScheduleExceptionRequest.class);
        when(req.date()).thenReturn(date);
        when(req.type()).thenReturn(ScheduleExceptionType.DAY_OFF);
        when(exceptionRepo.findByDoctorIdAndDateBetween(7L, date, date)).thenReturn(List.of());
        when(slotRepo.findFutureByDoctorForUpdate(eq(7L), any(LocalDate.class)))
                .thenReturn(List.of());

        service.addException(req);
        verify(exceptionRepo).save(any(ScheduleException.class));
        verify(slotGen).generateForDoctor(doctor, date, date);
    }

    @Test
    void duplicateDayOffIsRejected() {
        when(currentUser.getCurrentDoctor()).thenReturn(doctor);
        ScheduleExceptionRequest req = mock(ScheduleExceptionRequest.class);
        when(req.date()).thenReturn(date);
        when(req.type()).thenReturn(ScheduleExceptionType.DAY_OFF);
        ScheduleException dayOff = ScheduleException.builder()
                .date(date).doctor(doctor).type(ScheduleExceptionType.DAY_OFF).build();
        when(exceptionRepo.findByDoctorIdAndDateBetween(7L, date, date))
                .thenReturn(List.of(dayOff));

        assertThrows(BusinessException.class, () -> service.addException(req));
        verify(slotRepo, never()).findFutureByDoctorForUpdate(anyLong(), any(LocalDate.class));
    }
}
