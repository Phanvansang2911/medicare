package com.example.medicare.service;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {
    private final JavaMailSender mailSender;
    @Value("${spring.mail.username:}")
    private String senderAddress;
    /**
     * Sends email and propagates SMTP failures to the caller.
     * Used by the notification outbox and password reset sender.
     */
    public void sendEmailStrict(
            String to,
            String subject,
            String body
    ) {
        SimpleMailMessage message = new SimpleMailMessage();
        if (senderAddress != null && !senderAddress.isBlank()) {
            message.setFrom(senderAddress.trim());
        }
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        mailSender.send(message);
    }
    /**
     * Best-effort email delivery.
     */
    public void sendEmail(
            String to,
            String subject,
            String body
    ) {
        try {
            sendEmailStrict(to, subject, body);
            log.info("Email sent successfully");
        } catch (Exception e) {
            log.error(
                    "Email delivery failed: {}",
                    e.getClass().getSimpleName()
            );
        }
    }
}
