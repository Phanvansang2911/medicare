package com.example.medicare.service;

import com.example.medicare.config.BookingProperties;
import com.example.medicare.dto.AppointmentResponse;
import com.example.medicare.dto.CancelRequest;
import com.example.medicare.dto.RejectRequest;
import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.Doctor;
import com.example.medicare.entity.Patient;
import com.example.medicare.entity.Slot;
import com.example.medicare.entity.User;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.SlotStatus;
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

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AppointmentMutationLockTest {
    private static final long ID = 801L;
    @Mock private AppointmentRepository apptRepo;
    @Mock private SlotRepository slotRepo;
    @Mock private AppointmentStatusHistoryRepository historyRepo;
    @Mock private CurrentUserService currentUserService;
    @Mock private BookingProperties props;
    @Mock private NotificationService notifService;
    @Mock private EmailService emailService;
    @Mock private NotificationOutboxService outboxService;
    @Mock private Appointment appointment;
    @Mock private Patient patient;
    @Mock private Doctor doctor;
    @Mock private User patientUser;
    @Mock private User doctorUser;
    @Mock private Slot slot;
    @InjectMocks private AppointmentService service;

    @BeforeEach
    void setup() {
        when(apptRepo.findByIdForUpdate(ID)).thenReturn(Optional.of(appointment));
        when(appointment.getPatient()).thenReturn(patient);
        when(patient.getId()).thenReturn(20L);
        when(patient.getUser()).thenReturn(patientUser);
        when(patientUser.getFullName()).thenReturn("Patient Test");
        when(patientUser.getEmail()).thenReturn("patient@example.invalid");
        when(appointment.getDoctor()).thenReturn(doctor);
        when(doctor.getId()).thenReturn(30L);
        when(doctor.getUser()).thenReturn(doctorUser);
        when(doctorUser.getFullName()).thenReturn("Doctor Test");
        when(appointment.getSlot()).thenReturn(slot);
        when(slot.getStatus()).thenReturn(SlotStatus.BOOKED);
        when(slot.getSlotDate()).thenReturn(LocalDate.now().plusDays(5));
        when(slot.getStartTime()).thenReturn(LocalTime.of(9, 0));
        when(props.getMinAdvanceHours()).thenReturn(2);
        when(currentUserService.getCurrentPatient()).thenReturn(patient);
        when(currentUserService.getCurrentDoctor()).thenReturn(doctor);
    }

    private void withMockedResponse(Runnable operation) {
        try (MockedStatic<AppointmentResponse> responses = mockStatic(AppointmentResponse.class)) {
            AppointmentResponse expected = mock(AppointmentResponse.class);
            responses.when(() -> AppointmentResponse.from(appointment)).thenReturn(expected);
            operation.run();
            // Ensure the service took the pessimistic locking path, not the plain findById path.
            verify(apptRepo).findByIdForUpdate(ID);
            verify(apptRepo, never()).findById(anyLong());
        }
    }

    @Test
    void cancelLocksAppointmentBeforeCheckingStatusAndReleasingSlot() {
        when(appointment.getStatus()).thenReturn(AppointmentStatus.PENDING);
        when(currentUserService.getCurrentUser()).thenReturn(patientUser);
        withMockedResponse(() -> service.cancelByPatient(ID, new CancelRequest("Changed plans")));
        verify(slot).setStatus(SlotStatus.AVAILABLE);
        verify(apptRepo).save(appointment);
        verify(historyRepo).save(any());
    }

    @Test
    void confirmLocksAppointmentBeforeChangingStateAndSendingNotification() {
        when(appointment.getStatus()).thenReturn(AppointmentStatus.PENDING);
        when(currentUserService.getCurrentUser()).thenReturn(doctorUser);
        withMockedResponse(() -> service.confirm(ID));
        verify(appointment).setStatus(AppointmentStatus.CONFIRMED);
        verify(apptRepo).save(appointment);
        verify(notifService).push(any(), any(), any(), any());
    }

    @Test
    void rejectLocksAppointmentBeforeChangingStateAndReleasingSlot() {
        when(appointment.getStatus()).thenReturn(AppointmentStatus.PENDING);
        when(currentUserService.getCurrentUser()).thenReturn(doctorUser);
        withMockedResponse(() -> service.reject(ID, new RejectRequest("Not available")));
        verify(appointment).setStatus(AppointmentStatus.REJECTED);
        verify(slot).setStatus(SlotStatus.AVAILABLE);
        verify(apptRepo).save(appointment);
    }
}
