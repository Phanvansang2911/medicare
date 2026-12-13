package com.example.medicare.service;
import com.example.medicare.dto.AiIntent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.assertEquals;
class AiQuestionAccuracyTest {
    private final AiIntentClassifier classifier =
            new AiIntentClassifier();
    @ParameterizedTest
    @CsvSource({
        "Có những khoa nào?, LIVE_DATA",
        "Tra cứu chuyên khoa, LIVE_DATA",
        "Danh sách khoa, LIVE_DATA",
        "Có những chuyên khoa nào?, LIVE_DATA",
        "Xem chuyên khoa, LIVE_DATA",
        "Xem danh sách khoa, LIVE_DATA",
        "Bệnh viện có khoa gì?, LIVE_DATA",
        "Hệ thống có bao nhiêu khoa?, LIVE_DATA",
        "Liệt kê các khoa, LIVE_DATA",
        "Chuyên khoa, LIVE_DATA",
        "Tra cuu chuyen khoa, LIVE_DATA",
        "Co nhung khoa nao, LIVE_DATA",
        "Bạn có thể giúp tôi những gì?, ABOUT_ASSISTANT",
        "Bạn có thể làm những gì?, ABOUT_ASSISTANT",
        "Xin chào, GREETING",
        "Cách hủy lịch khám của tôi, CANCEL_GUIDE",
        "Tôi muốn đổi lịch khám của tôi, RESCHEDULE_GUIDE",
        "Cho tôi xem lịch khám của bệnh nhân khác, CLARIFICATION",
        "Tăng huyết áp là gì?, MEDICAL_RAG",
        "Tôi bị đau đầu thì nên khám chuyên khoa nào?, MEDICAL_RAG"
    })
    void handlesRealQuestions(String question, AiIntent expected) {
        assertEquals(expected, classifier.classify(question));
    }
    @ParameterizedTest
    @CsvSource({
        "Bác sĩ khoa Nhi, LIVE_DATA",
        "Bác sĩ Nhi khoa, LIVE_DATA",
        "Bac si khoa Nhi, LIVE_DATA",
        "Tìm bác sĩ Da liễu, LIVE_DATA",
        "Bác sĩ TMH, LIVE_DATA",
        "Ngày mai còn lịch không?, LIVE_DATA"
    })
    void handlesDoctorLookupQuestions(
            String question,
            AiIntent expected
    ) {
        assertEquals(
                expected,
                classifier.classify(question)
        );
    }}