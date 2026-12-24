package com.securecommerce.platform.auth.service;

/** A committed password-reset challenge whose code still has to be e-mailed. */
public record PasswordResetOtpIssued(String email, String recipientName, String otp, int expiryMinutes) {

    /** The code must never reach a log through the default record representation. */
    @Override
    public String toString() {
        return "PasswordResetOtpIssued[redacted]";
    }
}
