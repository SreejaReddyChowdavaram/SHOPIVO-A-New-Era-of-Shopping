package com.securecommerce.platform.auth.service;

import com.securecommerce.platform.auth.dto.ForgotPasswordRequestOtpRequest;
import com.securecommerce.platform.auth.dto.ResetPasswordRequest;
import com.securecommerce.platform.auth.dto.VerifyOtpRequest;
import com.securecommerce.platform.auth.entity.PasswordResetOtp;
import com.securecommerce.platform.auth.repository.PasswordResetOtpRepository;
import com.securecommerce.platform.mail.service.EmailService;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * PasswordResetService — Manages secure OTP generation, verification, and password updates.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PasswordResetService {

    private static final String PURPOSE = "PASSWORD_RESET";

    private final UserRepository userRepository;
    private final PasswordResetOtpRepository otpRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final ApplicationEventPublisher events;

    @Value("${app.mail.otp-expiry-minutes:10}")
    private int otpExpiryMinutes = 10;

    @Value("${app.mail.resend-cooldown-seconds:60}")
    private int resendCooldownSeconds = 60;

    @Value("${app.mail.max-attempts:5}")
    private int maxAttempts = 5;

    @Value("${app.mail.max-challenges-per-hour:5}")
    private int maxChallengesPerHour = 5;

    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * Request a 6-digit OTP code sent to the registered email address.
     *
     * The response is the same whether or not a code was issued: an unknown address, another portal's
     * account, a disabled account, the resend cooldown and the hourly cap are all indistinguishable.
     */
    @Transactional
    public Map<String, Object> requestOtp(ForgotPasswordRequestOtpRequest request) {
        String email = normalize(request.getEmail());
        User.Role portalRole = request.getPortalRole();

        // Checked before the account lookup, so it says nothing about the account.
        if (!emailService.isConfigured()) {
            log.warn("Password reset requested but the email delivery service is unconfigured.");
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Email delivery service is currently not configured or unavailable on the server. Please contact system administrator."
            );
        }

        // Hashed before the account lookup, so the slow step takes place for every request.
        String plainOtp = String.valueOf(100000 + secureRandom.nextInt(900000));
        String otpHash = passwordEncoder.encode(plainOtp);

        lockAccount(email, portalRole)
                .filter(User::isEnabled)
                .filter(user -> mayIssueChallenge(user, email, portalRole))
                .ifPresent(user -> {
                    Instant now = Instant.now();
                    otpRepository.invalidatePreviousOtps(user.getId(), PURPOSE, now);
                    otpRepository.save(PasswordResetOtp.builder()
                            .userId(user.getId())
                            .email(email)
                            .portalRole(portalRole)
                            .otpHash(otpHash)
                            .purpose(PURPOSE)
                            .expiresAt(now.plus(Duration.ofMinutes(otpExpiryMinutes)))
                            .attempts(0)
                            .maxAttempts(maxAttempts)
                            .lastSentAt(now)
                            .build());
                    events.publishEvent(new PasswordResetOtpIssued(
                            user.getEmail(), user.getFirstName(), plainOtp, otpExpiryMinutes));
                    log.info("Password reset challenge issued for user #{}", user.getId());
                });

        return Map.of(
                "success", true,
                "message", "If an account matches these details, a 6-digit verification code has been sent to its email address.",
                "email", email,
                "maskedEmail", email,
                "cooldownSeconds", resendCooldownSeconds,
                "expiresInMinutes", otpExpiryMinutes
        );
    }

    /**
     * Verify the 6-digit OTP code.
     * On success, issues a single-use reset token for Step 3.
     *
     * A rejected code must still commit its attempt, hence noRollbackFor.
     */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public Map<String, Object> verifyOtp(VerifyOtpRequest request) {
        PasswordResetOtp challenge = redeemOtp(
                normalize(request.getEmail()), request.getPortalRole(), request.getOtp());

        String resetToken = UUID.randomUUID().toString();
        challenge.setResetToken(resetToken);
        otpRepository.save(challenge);

        return Map.of(
                "verified", true,
                "resetToken", resetToken,
                "message", "Verification code confirmed successfully."
        );
    }

    /**
     * Reset password after OTP verification, or directly with an OTP that has not been verified yet.
     *
     * Every rejection happens before the first password write; see verifyOtp for noRollbackFor.
     */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public Map<String, Object> resetPassword(ResetPasswordRequest request) {
        String email = normalize(request.getEmail());
        User.Role portalRole = request.getPortalRole();

        if (request.getNewPassword() == null || !request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "New password and confirmation do not match.");
        }

        boolean hasToken = request.getResetToken() != null && !request.getResetToken().isBlank();
        PasswordResetOtp challenge = hasToken
                ? redeemToken(email, portalRole, request.getResetToken().trim())
                : redeemOtp(email, portalRole, request.getOtp());

        User user = userRepository.findById(challenge.getUserId()).orElseThrow(PasswordResetService::rejected);

        // Preserves seller approval status, user role, and user active status
        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        if (user.getAuthProvider() == User.AuthProvider.GOOGLE) {
            user.setAuthProvider(User.AuthProvider.LINKED);
            log.info("User #{} upgraded to LINKED after OTP password setup", user.getId());
        }
        userRepository.save(user);

        challenge.setConsumedAt(Instant.now());
        otpRepository.save(challenge);
        otpRepository.invalidatePreviousOtps(user.getId(), PURPOSE, Instant.now());

        log.info("Password reset completed for user #{} (role: {})", user.getId(), user.getRole());

        return Map.of(
                "success", true,
                "message", "Your password has been updated successfully. Please sign in with your new password."
        );
    }

    /**
     * Locks the account row for the rest of the transaction. Issuing, verifying and redeeming all take
     * this one lock first, so parallel requests for an account see each other's counter and consumption.
     */
    private Optional<User> lockAccount(String email, User.Role portalRole) {
        return userRepository.findByEmailForUpdate(email).filter(user -> user.getRole() == portalRole);
    }

    private boolean mayIssueChallenge(User user, String email, User.Role portalRole) {
        Instant now = Instant.now();
        boolean coolingDown = activeChallenge(email, portalRole)
                .map(PasswordResetOtp::getLastSentAt)
                .filter(sent -> sent.isAfter(now.minusSeconds(resendCooldownSeconds)))
                .isPresent();
        return !coolingDown && otpRepository.countByUserIdAndPurposeAndCreatedAtAfter(
                user.getId(), PURPOSE, now.minus(Duration.ofHours(1))) < maxChallengesPerHour;
    }

    private Optional<PasswordResetOtp> activeChallenge(String email, User.Role portalRole) {
        return otpRepository.findTopByEmailIgnoreCaseAndPortalRoleAndConsumedAtIsNullOrderByCreatedAtDesc(email, portalRole);
    }

    /** Returns the account's active challenge if the code is right; otherwise records the attempt and rejects. */
    private PasswordResetOtp redeemOtp(String email, User.Role portalRole, String otp) {
        String entered = otp != null ? otp.trim() : "";
        PasswordResetOtp challenge = lockAccount(email, portalRole)
                .flatMap(user -> activeChallenge(email, portalRole))
                .orElse(null);
        if (challenge == null) {
            passwordEncoder.encode(entered); // same cost as the comparison below
            throw rejected();
        }

        boolean matches = passwordEncoder.matches(entered, challenge.getOtpHash());

        // Once exchanged for a reset token the code itself is spent.
        if (challenge.getResetToken() != null) {
            throw rejected();
        }
        if (challenge.isExpired() || challenge.isExceededAttempts()) {
            challenge.setConsumedAt(Instant.now());
            otpRepository.save(challenge);
            throw rejected();
        }
        if (!matches) {
            challenge.setAttempts(challenge.getAttempts() + 1);
            if (challenge.isExceededAttempts()) {
                challenge.setConsumedAt(Instant.now());
            }
            otpRepository.save(challenge);
            throw rejected();
        }
        return challenge;
    }

    private PasswordResetOtp redeemToken(String email, User.Role portalRole, String resetToken) {
        return lockAccount(email, portalRole)
                .flatMap(user -> otpRepository.findByResetTokenAndConsumedAtIsNull(resetToken)
                        .filter(challenge -> challenge.getUserId().equals(user.getId())))
                .filter(challenge -> !challenge.isExpired())
                .orElseThrow(PasswordResetService::rejected);
    }

    /** One message for every cause, so a caller cannot learn whether an account or challenge exists. */
    private static ResponseStatusException rejected() {
        return new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Invalid or expired verification code. Please request a new code.");
    }

    private static String normalize(String email) {
        return email != null ? email.toLowerCase().trim() : "";
    }

    /**
     * Masks an email address for safe display in UI: "c***r@example.com".
     */
    public String maskEmail(String email) {
        if (email == null || !email.contains("@")) {
            return email;
        }
        int atIndex = email.indexOf('@');
        String namePart = email.substring(0, atIndex);
        String domainPart = email.substring(atIndex);

        if (namePart.length() <= 2) {
            return namePart.charAt(0) + "***" + domainPart;
        }
        return namePart.charAt(0) + "***" + namePart.charAt(namePart.length() - 1) + domainPart;
    }
}

