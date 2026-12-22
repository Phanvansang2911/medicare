package com.example.medicare.service;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
@Slf4j
@Service
public class PasswordResetMailSender {
    private final EmailService emailService;
    private final ThreadPoolExecutor executor =
            new ThreadPoolExecutor(
                    2,
                    2,
                    0L,
                    TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(50),
                    new ThreadPoolExecutor.AbortPolicy()
            );
    public PasswordResetMailSender(
            EmailService emailService
    ) {
        this.emailService = emailService;
    }
    public void send(String email, String otp) {
        long deadline = System.nanoTime()
                + TimeUnit.MINUTES.toNanos(4);
        try {
            executor.execute(() -> {
                if (System.nanoTime() - deadline >= 0) {
                    return;
                }
                try {
                    emailService.sendEmailStrict(
                            email,
                            "MediCare - Password Reset Verification",
                            """
                            Your MediCare password reset code is: %s
                            This code expires in 5 minutes.
                            Do not share this code with anyone.
                            If you did not request a password reset,
                            please ignore this email.
                            """.formatted(otp)
                    );
                } catch (Exception ex) {
                    log.warn("Password reset email delivery failed.");
                }
            });
        } catch (RejectedExecutionException ex) {
            log.warn("Password reset email queue is full.");
        }
    }
    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}