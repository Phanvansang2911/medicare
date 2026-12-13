package com.example.medicare.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AiChatRequest(
        @NotBlank(message = "Vui lòng nhập câu hỏi")
        @Size(max = 1200, message = "Câu hỏi không được vượt quá 1200 ký tự")
        String question
) {}