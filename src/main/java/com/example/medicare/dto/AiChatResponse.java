package com.example.medicare.dto;

import java.util.List;

public record AiChatResponse(
        String answer,
        List<Source> sources,
        boolean grounded
) {
    public record Source(String fileName, String source, Integer pageNumber) {}
}