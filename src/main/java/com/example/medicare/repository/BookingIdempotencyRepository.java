package com.example.medicare.repository;

import com.example.medicare.entity.BookingIdempotency;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface BookingIdempotencyRepository extends JpaRepository<BookingIdempotency, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from BookingIdempotency b where b.patientId = :patientId and b.idempotencyKey = :key")
    Optional<BookingIdempotency> lockByPatientAndKey(@Param("patientId") Long patientId,
                                                      @Param("key") String key);
}