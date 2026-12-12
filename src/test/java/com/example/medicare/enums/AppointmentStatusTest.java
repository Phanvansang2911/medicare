package com.example.medicare.enums;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AppointmentStatusTest {
    @Test
    void confirmedCanReturnToPending() {
        assertTrue(
            AppointmentStatus.CONFIRMED.canTransitionTo(
                AppointmentStatus.PENDING
            )
        );
    }
    @Test
    void arrivedCannotBecomeNoShow() {
        assertFalse(
            AppointmentStatus.ARRIVED.canTransitionTo(
                AppointmentStatus.NO_SHOW
            )
        );
    }
    @Test
    void completedCannotReturnToPending() {
        assertFalse(
            AppointmentStatus.COMPLETED.canTransitionTo(
                AppointmentStatus.PENDING
            )
        );
    }
    @Test
    void pendingCanBeConfirmed() {
        assertTrue(
            AppointmentStatus.PENDING.canTransitionTo(
                AppointmentStatus.CONFIRMED
            )
        );
    }
}