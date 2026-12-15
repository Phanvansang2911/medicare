package com.example.medicare.dto;
/**
 * Public doctor directory response.
 * Does not expose account IDs or private contact information.
 */
public record DoctorPublicResponse(
        Long id,
        String fullName,
        Long specialtyId,
        String specialtyName,
        String degree,
        String description,
        boolean active,
        String avatarUrl,
        Integer practiceStartYear,
        String education,
        String workExperience,
        String expertise
) {
    public static DoctorPublicResponse from(DoctorResponse d) {
        return new DoctorPublicResponse(
                d.id(),
                d.fullName(),
                d.specialtyId(),
                d.specialtyName(),
                d.degree(),
                d.description(),
                d.active(),
                d.avatarUrl(),
                d.practiceStartYear(),
                d.education(),
                d.workExperience(),
                d.expertise()
        );
    }
}
