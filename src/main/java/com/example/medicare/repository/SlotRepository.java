package com.example.medicare.repository;

import com.example.medicare.entity.Slot;
import com.example.medicare.enums.SlotStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

public interface SlotRepository extends JpaRepository<Slot, Long> {

    @Query("SELECT s.doctor.id FROM Slot s WHERE s.id = :id")
    Optional<Long> findDoctorId(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Slot s WHERE s.id = :id")
    Optional<Slot> findByIdForUpdate(@Param("id") Long id);

    /** Locks existing slots before changing schedules or adding a day off. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Slot s WHERE s.doctor.id = :doctorId AND s.slotDate >= :fromDate ORDER BY s.id")
    List<Slot> findFutureByDoctorForUpdate(@Param("doctorId") Long doctorId,
                                           @Param("fromDate") LocalDate fromDate);

    /** Locks existing slots during daily reconciliation. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Slot s WHERE s.doctor.id = :doctorId AND s.slotDate = :date ORDER BY s.id")
    List<Slot> findByDoctorIdAndSlotDateForUpdate(@Param("doctorId") Long doctorId,
                                                   @Param("date") LocalDate date);

    boolean existsByDoctorIdAndSlotDateAndStartTime(Long doctorId, LocalDate date, LocalTime startTime);

    List<Slot> findByDoctorIdAndSlotDateAndStatusOrderByStartTimeAsc(
            Long doctorId, LocalDate date, SlotStatus status);

    List<Slot> findByDoctorIdAndSlotDateOrderByStartTimeAsc(Long doctorId, LocalDate date);

    Optional<Slot> findByIdAndStatus(Long id, SlotStatus status);
}
