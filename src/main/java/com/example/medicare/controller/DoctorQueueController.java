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
@RequestMapping("/api/v2/doctor/queue")
@RequiredArgsConstructor
@PreAuthorize("hasRole('DOCTOR')")
public class DoctorQueueController {
    private final QueueManagementService queueService;

    @GetMapping
    public Page<QueueTicketResponse> list(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) QueueTicketStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return queueService.doctorQueue(date, status, page, size);
    }

    @PostMapping("/call-next")
    public QueueTicketResponse callNext() {
        return queueService.callNextForCurrentDoctor();
    }
}
