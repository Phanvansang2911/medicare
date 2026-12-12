package com.example.medicare.service;

import com.example.medicare.dto.PatientResponse;
import com.example.medicare.dto.PatientUpdateRequest;
import com.example.medicare.entity.Patient;
import com.example.medicare.entity.User;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.PatientRepository;
import com.example.medicare.repository.UserRepository;
import com.example.medicare.security.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;

@Service
@RequiredArgsConstructor
public class PatientService {

    private static final ZoneId CLINIC_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final CurrentUserService currentUserService;
    private final PatientRepository patientRepository;
    private final UserRepository userRepository;

    // Not readOnly: CurrentUserService lazily creates a Patient if it does not exist.
    @Transactional
    public PatientResponse getMyProfile() {
        return PatientResponse.from(currentUserService.getCurrentPatient());
    }

    @Transactional
    public PatientResponse updateMyProfile(PatientUpdateRequest request) {
        if (request == null) {
            throw new BusinessException("Du lieu cap nhat khong hop le");
        }

        String fullName = request.fullName() == null ? "" : request.fullName().trim();
        String phone = normalizeOptional(request.phone());
        String address = normalizeOptional(request.address());

        if (fullName.isBlank() || fullName.length() > 255) {
            throw new BusinessException("Ho ten phai co tu 1 den 255 ky tu");
        }
        if (phone != null && phone.length() > 20) {
            throw new BusinessException("So dien thoai toi da 20 ky tu");
        }
        if (address != null && address.length() > 255) {
            throw new BusinessException("Dia chi toi da 255 ky tu");
        }
        if (request.dateOfBirth() != null &&
                request.dateOfBirth().isAfter(LocalDate.now(CLINIC_ZONE))) {
            throw new BusinessException("Ngay sinh khong duoc trong tuong lai");
        }

        Patient patient = currentUserService.getCurrentPatient();
        User user = patient.getUser();
        user.setFullName(fullName);
        user.setPhone(phone);
        patient.setDateOfBirth(request.dateOfBirth());
        patient.setGender(request.gender());
        patient.setAddress(address);

        // Save both aggregates in the same transaction; unexpected failures roll back.
        userRepository.save(user);
        patientRepository.save(patient);

        return PatientResponse.from(patient);
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}