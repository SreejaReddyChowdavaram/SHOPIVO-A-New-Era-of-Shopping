package com.securecommerce.platform.auth.service;

import com.securecommerce.platform.mail.service.EmailService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * E-mails reset codes after the challenge is committed and outside the HTTP request, so neither the
 * duration nor the failure of mail delivery tells the caller whether the account exists.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PasswordResetOtpMailer {

    private final EmailService emailService;

    private final ExecutorService executor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "password-reset-mail");
        t.setDaemon(true);
        return t;
    });

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOtpIssued(PasswordResetOtpIssued issued) {
        executor.execute(() -> {
            try {
                emailService.sendPasswordResetOtp(
                        issued.email(), issued.recipientName(), issued.otp(), issued.expiryMinutes());
            } catch (RuntimeException e) {
                log.error("Password reset e-mail could not be sent: {}", e.getMessage());
            }
        });
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
