package com.example.medicare.service;

import com.example.medicare.dto.PatientResponse;
import com.example.medicare.dto.PatientUpdateRequest;
import com.example.medicare.entity.Patient;
import com.example.medicare.entity.User;
import com.example.medicare.enums.Gender;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.PatientRepository;
import com.example.medicare.repository.UserRepository;
import com.example.medicare.security.CurrentUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PatientServiceTest {
    @Mock CurrentUserService currentUserService;
    @Mock PatientRepository patientRepository;
    @Mock UserRepository userRepository;
    @InjectMocks PatientService service;

    private Patient patient;
    private User user;

    @BeforeEach
    void setUp() {
        user = User.builder()
                .id(10L).fullName("Old Name").phone("0901234567")
                .email("patient@example.com").passwordHash("stored-hash").build();
        patient = Patient.builder().id(20L).user(user)
                .dateOfBirth(LocalDate.of(2000, 1, 2)).gender(Gender.FEMALE)
                .address("Old address").medicalNote("Doctor-only note").build();
    }

    @Test
    void getProfileReturnsExistingDataWithoutSaving() {
        when(currentUserService.getCurrentPatient()).thenReturn(patient);
        PatientResponse response = service.getMyProfile();
        assertEquals("Old Name", response.fullName());
        assertEquals("patient@example.com", response.email());
        assertEquals("Doctor-only note", response.medicalNote());
        verifyNoInteractions(patientRepository, userRepository);
    }

    @Test
    void updateSavesUserAndPatientWithTrimmedValues() {
        when(currentUserService.getCurrentPatient()).thenReturn(patient);
        PatientUpdateRequest request = new PatientUpdateRequest(
                "  New Name  ", "  0987654321  ", LocalDate.of(2001, 2, 3),
                Gender.MALE, "  New address  ");

        PatientResponse response = service.updateMyProfile(request);
        assertEquals("New Name", response.fullName());
        assertEquals("0987654321", response.phone());
        assertEquals(LocalDate.of(2001, 2, 3), response.dateOfBirth());
        assertEquals("MALE", response.gender());
        assertEquals("New address", response.address());
        verify(userRepository).save(user);
        verify(patientRepository).save(patient);
    }

    @Test
    void updateCannotChangeEmailPasswordOrMedicalNote() {
        when(currentUserService.getCurrentPatient()).thenReturn(patient);
        service.updateMyProfile(new PatientUpdateRequest("New", null, null, null, null));
        assertEquals("patient@example.com", user.getEmail());
        assertEquals("stored-hash", user.getPasswordHash());
        assertEquals("Doctor-only note", patient.getMedicalNote());
    }

    @Test
    void emptyOptionalFieldsAreCleared() {
        when(currentUserService.getCurrentPatient()).thenReturn(patient);
        PatientResponse response = service.updateMyProfile(
                new PatientUpdateRequest("New", "  ", null, null, "  "));
        assertNull(response.phone());
        assertNull(response.dateOfBirth());
        assertNull(response.gender());
        assertNull(response.address());
    }

    @Test
    void blankNameRejectedWithoutSaving() {
        assertThrows(BusinessException.class,
                () -> service.updateMyProfile(
                        new PatientUpdateRequest("  ", null, null, null, null)));
        verifyNoInteractions(currentUserService, patientRepository, userRepository);
    }

    @Test
    void longNameRejectedWithoutSaving() {
        assertThrows(BusinessException.class,
                () -> service.updateMyProfile(
                        new PatientUpdateRequest("A".repeat(256), null, null, null, null)));
        verifyNoInteractions(currentUserService, patientRepository, userRepository);
    }

    @Test
    void longPhoneRejectedWithoutSaving() {
        assertThrows(BusinessException.class,
                () -> service.updateMyProfile(
                        new PatientUpdateRequest("Valid", "1".repeat(21), null, null, null)));
        verifyNoInteractions(currentUserService, patientRepository, userRepository);
    }

    @Test
    void longAddressRejectedWithoutSaving() {
        assertThrows(BusinessException.class,
                () -> service.updateMyProfile(
                        new PatientUpdateRequest("Valid", null, null, null, "A".repeat(256))));
        verifyNoInteractions(currentUserService, patientRepository, userRepository);
    }

    @Test
    void futureBirthdayRejectedWithoutSaving() {
        assertThrows(BusinessException.class,
                () -> service.updateMyProfile(
                        new PatientUpdateRequest("Valid", null, LocalDate.now().plusDays(10), null, null)));
        verifyNoInteractions(currentUserService, patientRepository, userRepository);
    }

    @Test
    void missingRequestRejected() {
        assertThrows(BusinessException.class, () -> service.updateMyProfile(null));
        verifyNoInteractions(currentUserService, patientRepository, userRepository);
    }
}