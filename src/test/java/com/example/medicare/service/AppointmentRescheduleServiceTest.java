package com.example.medicare.service;

import com.example.medicare.config.BookingProperties;
import com.example.medicare.dto.AppointmentResponse;
import com.example.medicare.dto.RescheduleRequest;
import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.Doctor;
import com.example.medicare.entity.Patient;
import com.example.medicare.entity.Slot;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.AppointmentRepository;
import com.example.medicare.repository.AppointmentStatusHistoryRepository;
import com.example.medicare.repository.SlotRepository;
import com.example.medicare.security.CurrentUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AppointmentRescheduleServiceTest {

    private static final Long APPOINTMENT_ID = 55L;
    private static final Long PATIENT_ID = 7L;
    private static final Long OLD_SLOT_ID = 90L;
    private static final Long NEW_SLOT_ID = 91L;

    @Mock private AppointmentRepository apptRepo;
    @Mock private SlotRepository slotRepo;
    @Mock private AppointmentStatusHistoryRepository historyRepo;
    @Mock private CurrentUserService currentUserService;
    @Mock private BookingProperties props;
    @Mock private NotificationService notifService;
    @Mock private EmailService emailService;
    @Mock private Appointment appointment;
    @Mock private Patient patient;
    @Mock private Doctor doctor;
    @Mock private Slot oldSlot;
    @Mock private Slot newSlot;
    @Mock private RescheduleRequest request;

    @InjectMocks private AppointmentService service;

    @BeforeEach
    void setup() {
        when(currentUserService.getCurrentPatient()).thenReturn(patient);
        when(apptRepo.findByIdForUpdate(APPOINTMENT_ID)).thenReturn(Optional.of(appointment));
        when(appointment.getId()).thenReturn(APPOINTMENT_ID);
        when(appointment.getPatient()).thenReturn(patient);
        when(patient.getId()).thenReturn(PATIENT_ID);
        when(appointment.getStatus()).thenReturn(AppointmentStatus.CONFIRMED);
        when(appointment.getSlot()).thenReturn(oldSlot);
        when(oldSlot.getId()).thenReturn(OLD_SLOT_ID);
        when(oldSlot.getStatus()).thenReturn(SlotStatus.BOOKED);
        when(oldSlot.getSlotDate()).thenReturn(LocalDate.now().plusDays(3));
        when(oldSlot.getStartTime()).thenReturn(LocalTime.of(10, 0));
        when(props.getCancelMinHours()).thenReturn(2);
        when(props.getMinAdvanceHours()).thenReturn(2);
        when(props.getMaxAdvanceDays()).thenReturn(14);
        when(props.getConfirmTimeoutHours()).thenReturn(24);
        when(request.newSlotId()).thenReturn(NEW_SLOT_ID);
        when(slotRepo.findByIdForUpdate(NEW_SLOT_ID)).thenReturn(Optional.of(newSlot));
        when(newSlot.getStatus()).thenReturn(SlotStatus.AVAILABLE);
        when(newSlot.getDoctor()).thenReturn(doctor);
        when(doctor.isActive()).thenReturn(true);
        when(newSlot.getSlotDate()).thenReturn(LocalDate.now().plusDays(4));
        when(newSlot.getStartTime()).thenReturn(LocalTime.of(9, 0));
        when(newSlot.getEndTime()).thenReturn(LocalTime.of(9, 30));
        when(apptRepo.findOverlappingForPatient(eq(PATIENT_ID), any(LocalDate.class),
                any(LocalTime.class), any(LocalTime.class), eq(APPOINTMENT_ID)))
                .thenReturn(List.of());
    }

    @Test
    void validConfirmedRescheduleLocksAndMovesBothSlots() {
        try (MockedStatic<AppointmentResponse> response = mockStatic(AppointmentResponse.class)) {
            AppointmentResponse expected = mock(AppointmentResponse.class);
            response.when(() -> AppointmentResponse.from(appointment)).thenReturn(expected);
            assertSame(expected, service.rescheduleByPatient(APPOINTMENT_ID, request));
        }
        verify(apptRepo).findByIdForUpdate(APPOINTMENT_ID);
        verify(slotRepo).findByIdForUpdate(NEW_SLOT_ID);
        verify(newSlot).setStatus(SlotStatus.BOOKED);
        verify(oldSlot).setStatus(SlotStatus.AVAILABLE);
        verify(appointment).setSlot(newSlot);
        verify(appointment).setDoctor(doctor);
        verify(appointment).setConfirmedAt(null);
        verify(appointment).setStatus(AppointmentStatus.PENDING);
        verify(apptRepo).save(appointment);
    }

    @Test
    void pendingRescheduleKeepsPendingStatus() {
        when(appointment.getStatus()).thenReturn(AppointmentStatus.PENDING);
        try (MockedStatic<AppointmentResponse> response = mockStatic(AppointmentResponse.class)) {
            response.when(() -> AppointmentResponse.from(appointment))
                    .thenReturn(mock(AppointmentResponse.class));
            service.rescheduleByPatient(APPOINTMENT_ID, request);
        }
        verify(appointment, never()).setStatus(any(AppointmentStatus.class));
        verify(apptRepo, never()).countByPatientIdAndStatusIn(anyLong(), anyList());
        verify(apptRepo).save(appointment);
    }

    @Test
    void cannotChangeToSameSlot() {
        when(request.newSlotId()).thenReturn(OLD_SLOT_ID);
        assertThrows(BusinessException.class, () -> service.rescheduleByPatient(APPOINTMENT_ID, request));
        verify(slotRepo, never()).save(any(Slot.class));
    }

    @Test
    void cannotChangeToAlreadyBookedSlot() {
        when(newSlot.getStatus()).thenReturn(SlotStatus.BOOKED);
        assertThrows(BusinessException.class, () -> service.rescheduleByPatient(APPOINTMENT_ID, request));
        verify(slotRepo, never()).save(any(Slot.class));
        verify(appointment, never()).setSlot(any(Slot.class));
    }

    @Test
    void cannotChangeToInactiveDoctor() {
        when(doctor.isActive()).thenReturn(false);
        assertThrows(BusinessException.class, () -> service.rescheduleByPatient(APPOINTMENT_ID, request));
        verify(slotRepo, never()).save(any(Slot.class));
    }

    @Test
    void cannotChangeToSlotTooSoon() {
        when(newSlot.getSlotDate()).thenReturn(LocalDate.now());
        when(newSlot.getStartTime()).thenReturn(LocalTime.now().plusMinutes(20));
        assertThrows(BusinessException.class, () -> service.rescheduleByPatient(APPOINTMENT_ID, request));
        verify(slotRepo, never()).save(any(Slot.class));
    }

    @Test
    void cannotChangeBeyondBookingWindow() {
        when(newSlot.getSlotDate()).thenReturn(LocalDate.now().plusDays(20));
        assertThrows(BusinessException.class, () -> service.rescheduleByPatient(APPOINTMENT_ID, request));
        verify(slotRepo, never()).save(any(Slot.class));
    }

    @Test
    void cannotChangeToOverlappingAppointment() {
        when(apptRepo.findOverlappingForPatient(eq(PATIENT_ID), any(LocalDate.class),
                any(LocalTime.class), any(LocalTime.class), eq(APPOINTMENT_ID)))
                .thenReturn(List.of(mock(Appointment.class)));
        assertThrows(BusinessException.class, () -> service.rescheduleByPatient(APPOINTMENT_ID, request));
        verify(slotRepo, never()).save(any(Slot.class));
    }

    @Test
    void cannotRescheduleOtherPatientsAppointment() {
        Patient owner = mock(Patient.class);
        when(owner.getId()).thenReturn(999L);
        when(appointment.getPatient()).thenReturn(owner);
        assertThrows(BusinessException.class, () -> service.rescheduleByPatient(APPOINTMENT_ID, request));
        verify(slotRepo, never()).findByIdForUpdate(anyLong());
    }

    @Test
    void releasingExpiredBookingWindowBlocksOldSlot() {
        Slot closingSlot = mock(Slot.class);
        when(closingSlot.getStatus()).thenReturn(SlotStatus.BOOKED);
        when(closingSlot.getSlotDate()).thenReturn(LocalDate.now());
        when(closingSlot.getStartTime()).thenReturn(LocalTime.now().plusMinutes(15));
        ReflectionTestUtils.invokeMethod(service, "releaseSlot", closingSlot);
        verify(closingSlot).setStatus(SlotStatus.BLOCKED);
    }

    @Test
    void doesNotUnblockManuallyBlockedSlot() {
        Slot blockedSlot = mock(Slot.class);
        when(blockedSlot.getStatus()).thenReturn(SlotStatus.BLOCKED);
        ReflectionTestUtils.invokeMethod(service, "releaseSlot", blockedSlot);
        verify(blockedSlot, never()).setStatus(any(SlotStatus.class));
        verify(slotRepo, never()).save(blockedSlot);
    }

    @Test
    void releasingFutureSlotMakesItAvailable() {
        Slot futureSlot = mock(Slot.class);
        when(futureSlot.getStatus()).thenReturn(SlotStatus.BOOKED);
        when(futureSlot.getSlotDate()).thenReturn(LocalDate.now().plusDays(3));
        when(futureSlot.getStartTime()).thenReturn(LocalTime.of(9, 0));
        ReflectionTestUtils.invokeMethod(service, "releaseSlot", futureSlot);
        verify(futureSlot).setStatus(SlotStatus.AVAILABLE);
    }
}