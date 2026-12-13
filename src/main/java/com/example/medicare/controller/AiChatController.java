package com.example.medicare.controller;
import com.example.medicare.dto.AiChatRequest;
import com.example.medicare.dto.AiChatResponse;
import com.example.medicare.service.AiAssistantService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PATIENT')")
public class AiChatController {
    private final AiAssistantService assistantService;
    @PostMapping("/ask")
    public AiChatResponse ask(
            @Valid @RequestBody AiChatRequest request
    ) {
        return assistantService.ask(
                request.question(),
                request.context() == null
                        ? com.example.medicare.dto.AiConversationContext.empty()
                        : request.context()
        );
    }
}