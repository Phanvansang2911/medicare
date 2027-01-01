package com.example.medicare.controller;

import com.example.medicare.integration.IsolatedMySqlTest;
import com.example.medicare.dto.AiChatResponse;
import com.example.medicare.service.GeminiRagService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import java.util.List;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AiChatControllerSecurityTest extends IsolatedMySqlTest {
    @Autowired
    private MockMvc mockMvc;
    @MockBean
    private GeminiRagService ragService;
    private static final String REQUEST =
            "{\"question\":\"Role check\"}";
    @Test
    void anonymousCannotUseAi() throws Exception {
        mockMvc.perform(post("/api/ai/ask")
                .contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST))
                .andExpect(status().isForbidden());
    }
    @Test
    @WithMockUser(roles = "DOCTOR")
    void doctorCannotUseAi() throws Exception {
        mockMvc.perform(post("/api/ai/ask")
                .contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST))
                .andExpect(status().isForbidden());
    }
    @Test
    @WithMockUser(roles = "RECEPTIONIST")
    void receptionistCannotUseAi() throws Exception {
        mockMvc.perform(post("/api/ai/ask")
                .contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST))
                .andExpect(status().isForbidden());
    }
    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCannotUseAi() throws Exception {
        mockMvc.perform(post("/api/ai/ask")
                .contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST))
                .andExpect(status().isForbidden());
    }
    @Test
    @WithMockUser(roles = "PATIENT")
    void patientCanUseAi() throws Exception {
        when(ragService.ask("Role check"))
                .thenReturn(new AiChatResponse(
                        "Allowed", List.of(), false));
        mockMvc.perform(post("/api/ai/ask")
                .contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Allowed"));
    }
}
