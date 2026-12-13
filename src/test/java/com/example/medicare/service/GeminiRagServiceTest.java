package com.example.medicare.service;

import com.example.medicare.dto.AiChatResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GeminiRagServiceTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void answerWithFileCitationIsGrounded() throws Exception {
        JsonNode json = mapper.readTree("""
                {"steps":[{"type":"model_output","content":[{
                  "type":"text","text":"Nội dung có nguồn.",
                  "annotations":[{
                    "type":"file_citation","file_name":"guideline.pdf",
                    "source":"fileSearchStores/demo/documents/a","page_number":3
                  }]
                }]}]}
                """);
        AiChatResponse result = GeminiRagService.parseResponse(json);
        assertTrue(result.grounded());
        assertEquals("Nội dung có nguồn.", result.answer());
        assertEquals("guideline.pdf", result.sources().get(0).fileName());
        assertEquals(3, result.sources().get(0).pageNumber());
    }

    @Test
    void responseWithoutCitationsFailsClosed() throws Exception {
        JsonNode json = mapper.readTree("""
                {"steps":[{"type":"model_output","content":[{
                  "type":"text","text":"Câu trả lời không có nguồn"
                }]}]}
                """);
        AiChatResponse result = GeminiRagService.parseResponse(json);
        assertFalse(result.grounded());
        assertTrue(result.sources().isEmpty());
        assertTrue(result.answer().contains("Chưa tìm thấy"));
    }

    @Test
    void emptyResultFailsClosed() {
        AiChatResponse result = GeminiRagService.parseResponse(null);
        assertFalse(result.grounded());
        assertTrue(result.sources().isEmpty());
    }
}