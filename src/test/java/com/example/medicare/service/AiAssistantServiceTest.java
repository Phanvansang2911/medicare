package com.example.medicare.service;
import com.example.medicare.config.BookingProperties;
import com.example.medicare.dto.AiChatResponse;
import com.example.medicare.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class AiAssistantServiceTest {
    private GeminiRagService rag;
    private MediCareLiveDataService liveData;
    private BookingProperties props;
    private AiAssistantService assistant;
    @BeforeEach
    void setup() {
        rag = mock(GeminiRagService.class);
        liveData = mock(MediCareLiveDataService.class);
        props = mock(BookingProperties.class);
        assistant = new AiAssistantService(
                new AiIntentClassifier(),
                new MediCareKnowledgeService(props),
                rag,
                liveData
        );
    }
    @Test
    void greetingDoesNotCallGemini() {
        AiChatResponse response = assistant.ask("Xin chào");
        assertEquals("GREETING", response.answerType());
        assertTrue(response.sources().isEmpty());
        assertFalse(response.grounded());
        verifyNoInteractions(rag);
    }
    @Test
    void bookingGuideUsesActualConfiguration() {
        when(props.getMinAdvanceHours()).thenReturn(7);
        AiChatResponse response =
                assistant.ask("Hướng dẫn đặt lịch");
        assertEquals("SYSTEM_GUIDE", response.answerType());
        assertTrue(response.answer().contains("7 giờ"));
        verifyNoInteractions(rag);
    }
    @Test
    void cancellationUsesActualConfiguration() {
        when(props.getCancelMinHours()).thenReturn(9);
        AiChatResponse response =
                assistant.ask("Cách hủy lịch");
        assertTrue(response.answer().contains("9 giờ"));
        verifyNoInteractions(rag);
    }
    @Test
    void medicalQuestionUsesRag() {
        String question = "Tăng huyết áp là gì?";
        AiChatResponse expected = new AiChatResponse(
                "Medical answer",
                List.of(),
                false
        );
        when(rag.ask(question)).thenReturn(expected);
        assertEquals(expected, assistant.ask(question));
        verify(rag).ask(question);
    }
    @Test
    void liveDataUsesLocalServiceInsteadOfGemini() {
        String question = "Tôi có lịch khám nào?";
        AiChatResponse expected = new AiChatResponse(
                "Lịch hẹn thực tế",
                List.of(),
                false,
                "LIVE_DATA"
        );
        when(liveData.answer(question)).thenReturn(expected);
        assertEquals(expected, assistant.ask(question));
        verify(liveData).answer(question);
        verifyNoInteractions(rag);
    }
    @Test
    void rejectsPersonalEmail() {
        assertThrows(
                BusinessException.class,
                () -> assistant.ask("test@example.com")
        );
        verifyNoInteractions(rag);
    }
    @Test
    void rejectsPhoneNumber() {
        assertThrows(
                BusinessException.class,
                () -> assistant.ask("0901234567")
        );
        verifyNoInteractions(rag);
    }
    @Test
    void rejectsBlankQuestion() {
        assertThrows(
                BusinessException.class,
                () -> assistant.ask(" ")
        );
    }
    @Test
    void rejectsOversizedQuestion() {
        assertThrows(
                BusinessException.class,
                () -> assistant.ask("a".repeat(1201))
        );
    }
    @Test
    void followUpUsesLiveContextWithoutGemini() {
        var context =
                new com.example.medicare.dto.AiConversationContext(
                        1L, null, null, "SLOTS"
                );
        var expected = new AiChatResponse(
                "Lịch khám ngày mai",
                List.of(),
                false,
                "LIVE_DATA",
                context
        );
        when(liveData.answer("Ngày mai thì sao?", context))
                .thenReturn(expected);
        assertEquals(expected,
                assistant.ask("Ngày mai thì sao?", context));
        verifyNoInteractions(rag);
    }
    @Test
    void medicalQuestionDoesNotForwardLiveContext() {
        String question = "Tăng huyết áp là gì?";
        var context =
                new com.example.medicare.dto.AiConversationContext(
                        1L, 10L, null, "DOCTORS"
                );
        var expected = new AiChatResponse(
                "Medical answer", List.of(), false
        );
        when(rag.ask(question)).thenReturn(expected);
        assertEquals(expected, assistant.ask(question, context));
        verify(rag).ask(question);
        // Allow exact standalone specialty lookup without context.
        verify(liveData).answerStandaloneSpecialty(
                anyString()
        );
        // Medical questions must not invoke live queries.
        verifyNoMoreInteractions(liveData);
    }    @Test
    void standaloneSpecialtyDoesNotCallGemini() {
        String question = "Khoa nội";
        AiChatResponse expected = new AiChatResponse(
                "Danh sách bác sĩ Nội tổng quát",
                List.of(),
                false,
                "LIVE_DATA"
        );
        when(liveData.answerStandaloneSpecialty(question))
                .thenReturn(expected);
        assertEquals(expected, assistant.ask(question));
        verify(liveData)
                .answerStandaloneSpecialty(question);
        verifyNoInteractions(rag);
    }
    @Test
    void unknownStandaloneQueryStillUsesNormalRagRouting() {
        String question = "Tăng huyết áp là gì?";
        AiChatResponse expected = new AiChatResponse(
                "Medical answer",
                List.of(),
                false
        );
        when(liveData.answerStandaloneSpecialty(question))
                .thenReturn(null);
        when(rag.ask(question)).thenReturn(expected);
        assertEquals(expected, assistant.ask(question));
        verify(rag).ask(question);
    }}