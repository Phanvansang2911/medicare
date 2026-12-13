package com.example.medicare.service;
import com.example.medicare.dto.SpecialtyResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class AiSpecialtyResolverTest {
    private final List<SpecialtyResponse> specialties =
            List.of(
                    new SpecialtyResponse(
                            101L, "Nội tổng quát", "", true
                    ),
                    new SpecialtyResponse(
                            102L, "Nhi khoa", "", true
                    ),
                    new SpecialtyResponse(
                            103L, "Da liễu", "", true
                    ),
                    new SpecialtyResponse(
                            104L, "Tai mũi họng", "", true
                    )
            );
    @ParameterizedTest
    @CsvSource({
        "Bác sĩ khoa Nhi, 102",
        "Bác sĩ Nhi khoa, 102",
        "Bac si khoa Nhi, 102",
        "Tìm bác sĩ Nhi, 102",
        "Bác sĩ khoa Nội, 101",
        "Bác sĩ Nội khoa, 101",
        "Bác sĩ Nội tổng quát, 101",
        "Bác sĩ Da liễu, 103",
        "Bac si da lieu, 103",
        "Khoa Tai mũi họng, 104",
        "Bác sĩ TMH, 104",
        "Khoa trẻ em, 102"
    })
    void resolvesRealSpecialtyNames(
            String question,
            Long expectedId
    ) {
        var result = AiSpecialtyResolver.resolve(
                question, specialties
        );
        assertNotNull(result);
        assertEquals(expectedId, result.id());
    }
    @Test
    void doesNotInventUnknownSpecialty() {
        assertNull(AiSpecialtyResolver.resolve(
                "Bác sĩ khoa Không gian vũ trụ",
                specialties
        ));
    }
    @Test
    void supportsNewSpecialtiesWithoutHardcodedIds() {
        var result = AiSpecialtyResolver.resolve(
                "Bác sĩ khoa Tim mạch",
                List.of(new SpecialtyResponse(
                        900L, "Tim mạch", "", true
                ))
        );
        assertNotNull(result);
        assertEquals(900L, result.id());
    }
    @Test
    void excludesInactiveSpecialties() {
        assertNull(AiSpecialtyResolver.resolve(
                "Bác sĩ khoa Nhi",
                List.of(new SpecialtyResponse(
                        102L, "Nhi khoa", "", false
                ))
        ));
    }
    @Test
    void doesNotSilentlySelectMultipleSpecialties() {
        assertNull(AiSpecialtyResolver.resolve(
                "Bác sĩ khoa Nhi và Da liễu",
                specialties
        ));
    }
    @ParameterizedTest
    @CsvSource({
        "Nội, 101",
        "Noi, 101",
        "Khoa nội, 101",
        "Nội khoa, 101",
        "Nội tổng quát, 101",
        "Nhi, 102",
        "Khoa nhi, 102",
        "Nhi khoa, 102",
        "Da liễu, 103",
        "Da lieu, 103",
        "Khoa da liễu, 103",
        "Tai mũi họng, 104",
        "TMH, 104",
        "Khoa TMH, 104"
    })
    void resolvesStandaloneSpecialty(
            String question,
            Long expectedId
    ) {
        var selected = AiSpecialtyResolver.resolveStandalone(
                question, specialties
        );
        assertNotNull(selected);
        assertEquals(expectedId, selected.id());
    }
    @Test
    void standaloneMatchingDoesNotCaptureMedicalQuestions() {
        assertNull(AiSpecialtyResolver.resolveStandalone(
                "Bệnh nội tiết là gì?",
                specialties
        ));
    }
    @Test
    void standaloneMatchingRejectsUnknownSpecialty() {
        assertNull(AiSpecialtyResolver.resolveStandalone(
                "Khoa không tồn tại",
                specialties
        ));
    }
    @Test
    void standaloneMatchingDoesNotSelectMultipleSpecialties() {
        assertNull(AiSpecialtyResolver.resolveStandalone(
                "Nhi và Da liễu",
                specialties
        ));
    }}