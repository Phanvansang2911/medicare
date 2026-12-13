package com.example.medicare.service;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.time.DateTimeException;
import static org.junit.jupiter.api.Assertions.*;
class AiDateResolverTest {
    private final LocalDate today =
            LocalDate.of(2026, 12, 13);
    @Test
    void resolvesToday() {
        assertEquals(today,
                AiDateResolver.resolve("Hôm nay", today));
    }
    @Test
    void resolvesTomorrow() {
        assertEquals(today.plusDays(1),
                AiDateResolver.resolve("Ngày mai", today));
    }
    @Test
    void resolvesDayAfterTomorrow() {
        assertEquals(today.plusDays(2),
                AiDateResolver.resolve("Ngày kia", today));
    }
    @Test
    void resolvesVietnameseDate() {
        assertEquals(LocalDate.of(2026, 12, 20),
                AiDateResolver.resolve("Ngày 20/12", today));
    }
    @Test
    void resolvesFullVietnameseDate() {
        assertEquals(LocalDate.of(2027, 1, 10),
                AiDateResolver.resolve("10/01/2027", today));
    }
    @Test
    void resolvesIsoDate() {
        assertEquals(LocalDate.of(2026, 12, 25),
                AiDateResolver.resolve("2026-12-25", today));
    }
    @Test
    void resolvesNextYear() {
        assertEquals(LocalDate.of(2027, 1, 5),
                AiDateResolver.resolve("5/1", today));
    }
    @Test
    void rejectsInvalidDate() {
        assertThrows(DateTimeException.class,
                () -> AiDateResolver.resolve(
                        "31/02/2027", today
                ));
    }
    @Test
    void returnsNullWhenDateMissing() {
        assertNull(AiDateResolver.resolve(
                "Bác sĩ nào còn lịch?", today
        ));
    }
}