package com.example.medicare.service;

import com.example.medicare.dto.AppointmentHistoryResponse;
import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.Doctor;
import com.example.medicare.entity.Patient;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.AppointmentRepository;
import com.example.medicare.repository.AppointmentStatusHistoryRepository;
import com.example.medicare.security.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AppointmentHistoryService {
    private final AppointmentRepository appointmentRepository;
    private final AppointmentStatusHistoryRepository historyRepository;
    private final CurrentUserService currentUserService;

    @Transactional(readOnly = true)
    public List<AppointmentHistoryResponse> patientHistory(Long appointmentId) {
        Patient current = currentUserService.getCurrentPatient();
        Appointment appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy lịch"));
        if (!appointment.getPatient().getId().equals(current.getId())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Không có quyền xem lịch sử lịch hẹn");
        }
        return listHistory(appointmentId);
    }

    @Transactional(readOnly = true)
    public List<AppointmentHistoryResponse> doctorHistory(Long appointmentId) {
        Doctor current = currentUserService.getCurrentDoctor();
        Appointment appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy lịch"));
        if (!appointment.getDoctor().getId().equals(current.getId())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Không có quyền xem lịch sử lịch hẹn");
        }
        return listHistory(appointmentId);
    }

    private List<AppointmentHistoryResponse> listHistory(Long appointmentId) {
        return historyRepository.findByAppointmentIdOrderByChangedAtAscIdAsc(appointmentId)
                .stream()
                .map(AppointmentHistoryResponse::from)
                .toList();
    }
}