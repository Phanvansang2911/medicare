package com.example.medicare.dto;

import com.example.medicare.enums.Gender;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PatientUpdateRequestValidationTest {

    private static boolean valid(PatientUpdateRequest request) {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            return validator.validate(request).isEmpty();
        }
    }

    @Test
    void validPatientUpdateAccepted() {
        assertTrue(valid(new PatientUpdateRequest("Patient", "0901234567",
                LocalDate.of(2000, 1, 1), Gender.FEMALE, "Address")));
    }

    @Test
    void blankNameRejected() {
        assertFalse(valid(new PatientUpdateRequest("  ", null, null, null, null)));
    }

    @Test
    void longPhoneRejected() {
        assertFalse(valid(new PatientUpdateRequest("Name", "1".repeat(21), null, null, null)));
    }

    @Test
    void futureBirthdayRejected() {
        assertFalse(valid(new PatientUpdateRequest("Name", null,
                LocalDate.now().plusDays(10), null, null)));
    }

    @Test
    void sensitiveFieldsNotInWritableDto() {
        List<String> fields = Arrays.stream(PatientUpdateRequest.class.getRecordComponents())
                .map(component -> component.getName()).toList();
        assertFalse(fields.contains("email"));
        assertFalse(fields.contains("passwordHash"));
        assertFalse(fields.contains("medicalNote"));
        assertFalse(fields.contains("role"));
    }
}