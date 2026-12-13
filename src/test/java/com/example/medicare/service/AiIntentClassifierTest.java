package com.example.medicare.service;
import com.example.medicare.dto.AiIntent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.assertEquals;
class AiIntentClassifierTest {
    private final AiIntentClassifier classifier =
            new AiIntentClassifier();
    @ParameterizedTest
    @CsvSource({
            "Xin chào!, GREETING",
            "xin chao, GREETING",
            "Hello, GREETING",
            "Cảm ơn bạn, THANKS",
            "Bạn là ai?, ABOUT_ASSISTANT",
            "Bạn giúp được gì?, ABOUT_ASSISTANT",
            "MediCare là gì?, SYSTEM_OVERVIEW",
            "Tôi muốn đặt lịch khám, BOOKING_GUIDE",
            "dat lich nhu the nao, BOOKING_GUIDE",
            "Hướng dẫn đặt lịch, BOOKING_GUIDE",
            "Cách hủy lịch khám, CANCEL_GUIDE",
            "huy lich, CANCEL_GUIDE",
            "Tôi muốn đổi lịch khám, RESCHEDULE_GUIDE",
            "Quy định đặt lịch, BOOKING_RULES",
            "Đặt trước bao lâu?, BOOKING_RULES",
            "Xem lịch sử khám, APPOINTMENT_HISTORY",
            "Trạng thái lịch hẹn, APPOINTMENT_STATUS",
            "PENDING là gì?, APPOINTMENT_STATUS",
            "Tôi có lịch khám nào?, LIVE_DATA",
            "Có những chuyên khoa nào?, LIVE_DATA",
            "Bác sĩ nào còn lịch?, LIVE_DATA",
            "Tăng huyết áp là gì?, MEDICAL_RAG",
            "Triệu chứng của bệnh tiểu đường, MEDICAL_RAG",
            "Đau đầu có nguy hiểm không?, MEDICAL_RAG"
    })
    void classifiesQuestions(
            String question,
            AiIntent expected
    ) {
        assertEquals(
                expected,
                classifier.classify(question)
        );
    }
}