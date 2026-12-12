package com.example.medicare.controller;

import com.example.medicare.dto.QueueTicketResponse;
import com.example.medicare.enums.QueueTicketStatus;
import com.example.medicare.service.QueueManagementService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v2/reception/queue")
@RequiredArgsConstructor
@PreAuthorize("hasRole('RECEPTIONIST')")
public class ReceptionQueueController {
    private final QueueManagementService queueService;

    @GetMapping
    public Page<QueueTicketResponse> list(
            @RequestParam Long doctorId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) QueueTicketStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return queueService.receptionQueue(doctorId, date, status, page, size);
    }
}
