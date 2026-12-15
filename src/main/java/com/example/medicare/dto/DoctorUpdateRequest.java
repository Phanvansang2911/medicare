package com.example.medicare.dto;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Year;
public record DoctorUpdateRequest(
        @NotBlank @Size(max = 150) String fullName,
        @Size(max = 20) String phone,
        @Size(max = 100) String degree,
        @Size(max = 4000) String description,
        @Min(1900) Integer practiceStartYear,
        @Size(max = 4000) String education,
        @Size(max = 4000) String workExperience,
        @Size(max = 4000) String expertise
) {
    public DoctorUpdateRequest(
            String fullName,
            String phone,
            String degree,
            String description
    ) {
        this(
                fullName, phone, degree, description,
                null, null, null, null
        );
    }
    @AssertTrue(message = "Practice start year cannot be in the future")
    public boolean isPracticeStartYearValid() {
        return practiceStartYear == null
                || practiceStartYear <= Year.now().getValue();
    }
}
