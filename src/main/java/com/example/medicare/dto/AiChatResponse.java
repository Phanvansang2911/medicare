package com.example.medicare.dto;
import java.util.List;
public record AiChatResponse(
        String answer,
        List<Source> sources,
        boolean grounded,
        String answerType,
        AiConversationContext context
) {
    public AiChatResponse(
            String answer,
            List<Source> sources,
            boolean grounded
    ) {
        this(answer, sources, grounded, "MEDICAL_RAG", null);
    }
    public AiChatResponse(
            String answer,
            List<Source> sources,
            boolean grounded,
            String answerType
    ) {
        this(answer, sources, grounded, answerType, null);
    }
    public AiChatResponse withContext(
            AiConversationContext context
    ) {
        return new AiChatResponse(
                answer, sources, grounded, answerType, context
        );
    }
    public record Source(
            String fileName,
            String source,
            Integer pageNumber
    ) {}
}