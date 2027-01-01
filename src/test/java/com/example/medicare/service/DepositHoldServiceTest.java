package com.example.medicare.service;
import com.example.medicare.config.DepositProperties;
import com.example.medicare.config.BookingProperties;
import com.example.medicare.entity.DepositPolicySnapshot;
import com.example.medicare.repository.DepositPaymentEventRepository;
import com.example.medicare.repository.SlotRepository;
import java.time.Clock;
import java.time.ZoneOffset;
import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.DepositPayment;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.DepositStatus;
import com.example.medicare.repository.DepositPaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.Instant;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
@ExtendWith(MockitoExtension.class)
class DepositHoldServiceTest {
    @Mock
    private DepositPaymentRepository depositRepo;
    private static final Instant NOW = Instant.parse("2030-01-01T04:00:00Z");
    private final DepositPolicySnapshot policy = new DepositProperties().snapshot(new BookingProperties());
    private final DepositHoldService.HoldTerms terms = new DepositHoldService.HoldTerms(policy, 50000);
    private DepositHoldService service;
    @BeforeEach
    void setUp() {
        service = new DepositHoldService(
                depositRepo, mock(DepositPaymentEventRepository.class), mock(SlotRepository.class),
                new DepositProperties(), new BookingProperties(), Clock.fixed(NOW, ZoneOffset.UTC));
    }
    private Appointment appointment() {
        Instant now = NOW;
        return Appointment.builder()
                .id(100L)
                .status(AppointmentStatus.PENDING_PAYMENT)
                .bookedAt(now)
                .build();
    }
    @Test
    void holdDurationIsFifteenMinutes() {
        Instant now = NOW;
        assertEquals(15, policy.holdMinutes());
        assertEquals(150, policy.bookingLeadMinutes());
        assertEquals(135, policy.rescheduleLeadMinutes());
    }
    @Test
    void createsPendingDepositWithServerAmount() {
        Appointment a = appointment();
        when(depositRepo.findByAppointmentId(100L))
                .thenReturn(Optional.empty());
        when(depositRepo.save(any(DepositPayment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        DepositPayment payment = service.createForAppointment(a, terms);
        assertEquals(50000L, payment.getAmount());
        assertEquals("VND", payment.getCurrency());
        assertEquals("VNPAY", payment.getProvider());
        assertEquals(DepositStatus.PENDING, payment.getStatus());
        assertNull(payment.getOrderCode());
        assertEquals(policy, payment.getPolicySnapshot());
        assertNull(a.getExpiresAt());
        assertEquals(NOW.plusSeconds(900), payment.getExpiresAt());
        assertEquals(a.getBookedAt(), payment.getCreatedAt());
        assertSame(a, payment.getAppointment());
        assertNull(payment.getPaidAt());
        assertNull(payment.getPaymentLinkId());
        verify(depositRepo).save(payment);
    }
    @Test
    void rejectsUnpersistedAppointment() {
        Appointment a = appointment();
        a.setId(null);
        assertThrows(IllegalArgumentException.class,
                () -> service.createForAppointment(a, terms));
        verifyNoInteractions(depositRepo);
    }
    @Test
    void rejectsWrongAppointmentStatus() {
        Appointment a = appointment();
        a.setStatus(AppointmentStatus.CONFIRMED);
        assertThrows(IllegalStateException.class,
                () -> service.createForAppointment(a, terms));
        verifyNoInteractions(depositRepo);
    }
    @Test
    void rejectsInvalidExpiry() {
        Appointment a = appointment();
        a.setExpiresAt(a.getBookedAt().plusSeconds(60));
        assertThrows(IllegalStateException.class,
                () -> service.createForAppointment(a, terms));
        verifyNoInteractions(depositRepo);
    }
    @Test
    void rejectsExpiredHold() {
        Appointment a = appointment();
        Instant past = NOW.minusSeconds(1800);
        a.setBookedAt(past);
        assertThrows(IllegalStateException.class,
                () -> service.createForAppointment(a, terms));
        verifyNoInteractions(depositRepo);
    }
    @Test
    void rejectsDuplicateDeposit() {
        Appointment a = appointment();
        when(depositRepo.findByAppointmentId(100L))
                .thenReturn(Optional.of(new DepositPayment()));
        assertThrows(IllegalStateException.class,
                () -> service.createForAppointment(a, terms));
        verify(depositRepo, never()).save(any());
    }
    @Test
    void paymentRequiresDoctorConfirmation() {
        assertTrue(AppointmentStatus.PENDING_PAYMENT
                .canTransitionTo(AppointmentStatus.PENDING));
        assertFalse(AppointmentStatus.PENDING_PAYMENT
                .canTransitionTo(AppointmentStatus.CONFIRMED));
    }
}
