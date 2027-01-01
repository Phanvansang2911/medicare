package com.example.medicare.repository;

import com.example.medicare.entity.Appointment;
import jakarta.persistence.LockModeType;
import com.example.medicare.enums.AppointmentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Appointment a WHERE a.id = :id")
    Optional<Appointment> findByIdForUpdate(@Param("id") Long id);

    boolean existsByIdAndPatientId(Long id, Long patientId);

    int countByPatientIdAndStatusIn(Long patientId, List<AppointmentStatus> statuses);

    // 1. Thêm @EntityGraph cho hàm lấy danh sách của Bệnh nhân
    @EntityGraph(attributePaths = {"slot", "doctor", "doctor.user", "doctor.specialty", "patient", "patient.user"})
    Page<Appointment> findByPatientIdOrderByBookedAtDesc(Long patientId, Pageable pageable);

    // 2. Thêm @EntityGraph cho hàm lấy danh sách của Bác sĩ (phân trang)
    @EntityGraph(attributePaths = {"slot", "doctor", "doctor.user", "doctor.specialty", "patient", "patient.user"})
    Page<Appointment> findByDoctorIdAndStatusOrderByBookedAtDesc(
            Long doctorId, AppointmentStatus status, Pageable pageable);

    List<Appointment> findByStatusAndExpiresAtBefore(AppointmentStatus status, Instant now);
    /** Candidate IDs only; processing must re-read each appointment under a write lock. */
    @Query("SELECT a.id FROM Appointment a WHERE a.status = :status AND a.expiresAt <= :now")
    List<Long> findOverdueIds(@Param("status") AppointmentStatus status,
                              @Param("now") Instant now);

    // 3.
    @EntityGraph(attributePaths = {"slot", "doctor", "doctor.user", "doctor.specialty", "patient", "patient.user"})
    @Query("SELECT a FROM Appointment a ORDER BY a.bookedAt DESC")
    Page<Appointment> findAllForAdmin(Pageable pageable);

    @Query("""
        SELECT a FROM Appointment a
        JOIN FETCH a.slot s
        WHERE a.patient.id = :patientId
          AND a.status IN ('PENDING_PAYMENT','PENDING','CONFIRMED','ARRIVED')
          AND s.slotDate = :date
          AND s.startTime < :endTime
          AND s.endTime > :startTime
          AND (:excludeId IS NULL OR a.id <> :excludeId)
    """)
    List<Appointment> findOverlappingForPatient(@Param("patientId") Long patientId,
                                                @Param("date") LocalDate date,
                                                @Param("startTime") LocalTime startTime,
                                                @Param("endTime") LocalTime endTime,
                                                @Param("excludeId") Long excludeId);

    @Query("""
        SELECT COUNT(a) > 0 FROM Appointment a JOIN a.slot s
        WHERE a.doctor.id = :doctorId AND s.slotDate = :date
          AND s.startTime < :endTime AND s.endTime > :startTime
          AND a.status IN ('PENDING_PAYMENT','PENDING','CONFIRMED','ARRIVED')
          AND (:excludeId IS NULL OR a.id <> :excludeId)
    """)
    boolean hasDoctorOverlap(@Param("doctorId") Long doctorId, @Param("date") LocalDate date,
                             @Param("startTime") LocalTime startTime, @Param("endTime") LocalTime endTime,
                             @Param("excludeId") Long excludeId);

    @Query("""
        SELECT COUNT(a) > 0 FROM Appointment a WHERE a.slot.id = :slotId AND a.id <> :appointmentId
          AND a.status IN ('PENDING_PAYMENT','PENDING','CONFIRMED','ARRIVED','COMPLETED','NO_SHOW')
    """)
    boolean hasOtherSlotOwner(@Param("slotId") Long slotId, @Param("appointmentId") Long appointmentId);

    // 3. ĐÃ THÊM ĐẦY ĐỦ JOIN FETCH CHO BÁC SĨ VÀ BỆNH NHÂN
    @Query("""
        SELECT a FROM Appointment a
        JOIN FETCH a.slot s
        JOIN FETCH a.patient p
        JOIN FETCH p.user pu
        JOIN FETCH a.doctor d
        JOIN FETCH d.user du
        JOIN FETCH d.specialty ds
        WHERE a.doctor.id = :doctorId
          AND s.slotDate = :date
          AND a.status <> 'PENDING_PAYMENT'
          AND (:status IS NULL OR a.status = :status)
        ORDER BY s.startTime
    """)
    List<Appointment> findDoctorAppointmentsByDate(@Param("doctorId") Long doctorId,
                                                   @Param("date") LocalDate date,
                                                   @Param("status") AppointmentStatus status);

    /** Reception desk query. Only the required identity/slot relations are fetched. */
    @EntityGraph(attributePaths = {"slot", "patient", "patient.user", "doctor", "doctor.user"})
    @Query(value = """
            SELECT a FROM Appointment a JOIN a.slot s
            WHERE s.slotDate = :date
              AND a.status <> 'PENDING_PAYMENT'
              AND (:status IS NULL OR a.status = :status)
              AND (:doctorId IS NULL OR a.doctor.id = :doctorId)
            ORDER BY s.startTime ASC, a.id ASC
            """,
           countQuery = """
            SELECT COUNT(a) FROM Appointment a JOIN a.slot s
            WHERE s.slotDate = :date
              AND a.status <> 'PENDING_PAYMENT'
              AND (:status IS NULL OR a.status = :status)
              AND (:doctorId IS NULL OR a.doctor.id = :doctorId)
            """)
    Page<Appointment> findForReceptionOnDate(@Param("date") LocalDate date,
                                              @Param("status") AppointmentStatus status,
                                              @Param("doctorId") Long doctorId,
                                              Pageable pageable);
}
