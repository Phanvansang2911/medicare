package com.example.medicare.service;

import com.example.medicare.dto.ReceptionAppointmentResponse;
import com.example.medicare.entity.Appointment;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.AppointmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class ReceptionAppointmentQueryService {
    private final AppointmentRepository appointmentRepository;

    @Transactional(readOnly = true)
    public Page<ReceptionAppointmentResponse> findByDate(LocalDate date, AppointmentStatus status,
                                                          Long doctorId, int page, int size) {
        if (date == null || page < 0 || size < 1 || size > 100 ||
                (doctorId != null && doctorId < 1)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "Invalid reception search parameters (page >= 0, size 1-100, doctorId > 0)");
        }
        return appointmentRepository.findForReceptionOnDate(date, status, doctorId,
                        PageRequest.of(page, size))
                .map(ReceptionAppointmentResponse::from);
    }

    @Transactional(readOnly = true)
    public ReceptionAppointmentResponse getOne(Long id) {
        if (id == null || id < 1) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "Invalid appointment id");
        }
        Appointment appointment = appointmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND,
                        "Appointment not found"));
        return ReceptionAppointmentResponse.from(appointment);
    }
}
