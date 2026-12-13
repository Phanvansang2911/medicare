package com.example.medicare.service;
import com.example.medicare.dto.AiChatResponse;
import com.example.medicare.dto.AiConversationContext;
import com.example.medicare.dto.AiIntent;
import com.example.medicare.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.util.regex.Pattern;
@Service
@RequiredArgsConstructor
public class AiAssistantService {
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"
    );
    private static final Pattern PHONE = Pattern.compile(
            "(?<!\\d)(?:\\+?84|0)[\\s.-]?(?:\\d[\\s.-]?){8,10}(?!\\d)"
    );
    private final AiIntentClassifier classifier;
    private final MediCareKnowledgeService knowledgeService;
    private final GeminiRagService ragService;
    private final MediCareLiveDataService liveDataService;
    public AiChatResponse ask(String rawQuestion) {
        return ask(rawQuestion, null);
    }
    public AiChatResponse ask(
            String rawQuestion,
            AiConversationContext context
    ) {
        String question = rawQuestion == null
                ? ""
                : rawQuestion.trim();
        if (question.isBlank() || question.length() > 1200) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "Câu hỏi không hợp lệ."
            );
        }
        if (EMAIL.matcher(question).find()
                || PHONE.matcher(question).find()) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "Không nhập email, số điện thoại hoặc dữ liệu định danh."
            );
        }
        AiIntent intent = classifier.classify(question);
        if (context != null
                && context.topic() != null
                && classifier.isContextFollowUp(question)) {
            return liveDataService.answer(question, context);
        }
        if (intent == AiIntent.MEDICAL_RAG) {
            AiChatResponse specialtyAnswer =
                    liveDataService.answerStandaloneSpecialty(
                            question
                    );
            if (specialtyAnswer != null) {
                return specialtyAnswer;
            }
            return ragService.ask(question);
        }
        if (intent == AiIntent.LIVE_DATA) {
            return context == null
                    ? liveDataService.answer(question)
                    : liveDataService.answer(question, context);
        }
        return knowledgeService.answer(intent);
    }
}