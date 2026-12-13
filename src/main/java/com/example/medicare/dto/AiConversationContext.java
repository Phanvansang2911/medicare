package com.example.medicare.dto;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
public record AiConversationContext(
        @Positive Long specialtyId,
        @Positive Long doctorId,
        LocalDate date,
        @Pattern(regexp = "SPECIALTIES|DOCTORS|SLOTS")
        String topic
) {
    public static AiConversationContext empty() {
        return new AiConversationContext(
                null, null, null, null
        );
    }
}