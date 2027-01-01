package com.example.medicare.controller;

import com.example.medicare.config.VnpaySandboxProperties;
import com.example.medicare.service.VnpayPayments;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class VnpayIpnController {
    private final VnpayPayments payments;

    @GetMapping(VnpaySandboxProperties.IPN_PATH)
    public ResponseEntity<VnpayPayments.IpnReply> ipn(HttpServletRequest request) {
        if (!"GET".equals(request.getMethod())) {
            return ResponseEntity.status(405).build();
        }
        return ResponseEntity.ok(payments.ipn(request.getQueryString()));
    }
}
