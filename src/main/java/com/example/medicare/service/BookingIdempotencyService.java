package com.example.medicare.service;

import com.example.medicare.dto.AppointmentCreateRequest;
import com.example.medicare.dto.AppointmentResponse;
import com.example.medicare.entity.BookingIdempotency;
import com.example.medicare.entity.Patient;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.AppointmentRepository;
import org.springframework.transaction.annotation.Isolation;
import com.example.medicare.repository.BookingIdempotencyRepository;
import com.example.medicare.security.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;

/**
 * MySQL implementation: INSERT ... ON DUPLICATE KEY serializes even simultaneous
 * requests sharing the same (patient,key). Booking, history, notification and
 * idempotency marker all join ONE DB transaction; a failure rolls them back.
 */
@Service
@RequiredArgsConstructor
public class BookingIdempotencyService {
    private final JdbcTemplate jdbc;
    private final BookingIdempotencyRepository idempotencyRepo;
    private final AppointmentRepository appointmentRepo;
    private final AppointmentService appointmentService;
    private final CurrentUserService currentUserService;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AppointmentResponse book(AppointmentCreateRequest request, String suppliedKey) {
        if (request == null || request.slotId() == null || request.slotId() <= 0 ||
                request.reason() == null || request.reason().isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "Ná»™i dung Ä‘áº·t lá»‹ch khÃ´ng há»£p lá»‡");
        }
        String key = suppliedKey == null ? "" : suppliedKey.trim();
        if (!key.matches("[A-Za-z0-9][A-Za-z0-9._:-]{7,99}")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "Idempotency-Key pháº£i cÃ³ 8-100 kÃ½ tá»± há»£p lá»‡");
        }
        Patient patient = appointmentService.lockPatient(currentUserService.getCurrentPatient().getId());
        String payload = request.slotId() + "\n" + request.reason();
        if (request.quoteVersion() != null) {
            payload = "quote:v1\n" + request.slotId() + "\n" + request.reason().length() + "\n"
                    + request.reason() + "\n" + request.quoteVersion();
        }
        String fingerprint = sha256(payload);

        // MySQL InnoDB locks the unique (patient,key) row, including a concurrent
        // duplicate INSERT. A second transaction waits for the first to commit.
        jdbc.update("""
                INSERT INTO booking_idempotency
                    (patient_id, idempotency_key, payload_hash, created_at)
                VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE id = id
                """, patient.getId(), key, fingerprint,
                LocalDateTime.now(ZoneOffset.UTC));

        BookingIdempotency marker = idempotencyRepo
                .lockByPatientAndKey(patient.getId(), key)
                .orElseThrow(() -> new IllegalStateException("Missing idempotency marker"));
        if (!marker.getPayloadHash().equals(fingerprint)) {
            throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                    "Idempotency-Key đã được dùng với nội dung khác");
        }
        if (marker.getAppointmentId() != null) {
            // Return the same appointment (its current status may have changed).
            return appointmentService.bookingResponse(appointmentRepo.findByIdForUpdate(marker.getAppointmentId())
                    .orElseThrow(() -> new IllegalStateException("Idempotent booking not found")));
        }

        AppointmentResponse result = appointmentService.bookForLockedPatient(request, patient);
        marker.setAppointmentId(result.id());
        idempotencyRepo.save(marker);
        return result;
    }

    private static String sha256(String source) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(source.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
