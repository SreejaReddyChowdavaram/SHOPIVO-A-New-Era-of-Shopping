package com.securecommerce.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.mail.service.EmailService;
import com.securecommerce.platform.security.service.RateLimiterService;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Password-reset challenge security, exercised over HTTP with real committed transactions.
 *
 * Deliberately NOT @Transactional: a test-managed transaction would hide a rolled-back attempt
 * counter. Every state assertion reads committed rows through JdbcTemplate.
 */
abstract class AbstractPasswordResetSecurityTest {

    private static final String REQUEST = "/auth/forgot-password/request-otp";
    private static final String VERIFY = "/auth/forgot-password/verify-otp";
    private static final String RESET = "/auth/forgot-password/reset";
    private static final String OLD_PASSWORD = "Synthetic-Old-1!";
    private static final String NEW_PASSWORD = "Synthetic-New-2!";
    private static final String OTP = "654321";
    private static final String WRONG_OTP = "111111";
    private static final int MAX_ATTEMPTS = 5;

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private RateLimiterService rateLimiter;
    @MockitoBean private EmailService email;

    @BeforeEach
    void resetCollaborators() {
        rateLimiter.resetAll();
        when(email.isConfigured()).thenReturn(true);
    }

    // ── attempt counting ────────────────────────────────────────────────────

    @Test
    void wrongCodeAtVerifyIsCountedAfterTheRequestFails() throws Exception {
        User user = user(User.Role.CUSTOMER);
        long challenge = challenge(user, OTP, 600);

        assertThat(verifyOtp(user, WRONG_OTP).getStatus()).isEqualTo(400);
        assertThat(attempts(challenge)).isEqualTo(1);
        assertThat(verifyOtp(user, WRONG_OTP).getStatus()).isEqualTo(400);
        assertThat(attempts(challenge)).isEqualTo(2);
    }

    @Test
    void wrongCodeAtResetIsCountedAfterTheRequestFails() throws Exception {
        User user = user(User.Role.ADMIN);
        long challenge = challenge(user, OTP, 600);

        assertThat(resetWithOtp(user, WRONG_OTP).getStatus()).isEqualTo(400);
        assertThat(attempts(challenge)).isEqualTo(1);
    }

    @Test
    void correctCodeIsRejectedOnceTheLimitIsReached() throws Exception {
        User user = user(User.Role.ADMIN);
        long challenge = challenge(user, OTP, 600);

        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            verifyOtp(user, WRONG_OTP);
        }

        assertThat(attempts(challenge)).isEqualTo(MAX_ATTEMPTS);
        assertThat(consumed(challenge)).isTrue();
        assertThat(verifyOtp(user, OTP).getStatus()).isEqualTo(400);
        assertThat(resetWithOtp(user, OTP).getStatus()).isEqualTo(400);
        assertPassword(user, OLD_PASSWORD);
    }

    @Test
    void verifyAndResetShareOneAttemptBudget() throws Exception {
        User user = user(User.Role.CUSTOMER);
        long challenge = challenge(user, OTP, 600);

        for (int i = 0; i < 3; i++) verifyOtp(user, WRONG_OTP);
        for (int i = 0; i < 2; i++) resetWithOtp(user, WRONG_OTP);

        assertThat(attempts(challenge)).isEqualTo(MAX_ATTEMPTS);
        assertThat(resetWithOtp(user, OTP).getStatus()).isEqualTo(400);
        assertPassword(user, OLD_PASSWORD);
    }

    @Test
    void parallelWrongCodesCannotExceedTheLimit() throws Exception {
        User user = user(User.Role.CUSTOMER);
        long challenge = challenge(user, OTP, 600);

        List<Integer> statuses = inParallel(12, i -> () -> verifyOtp(user, WRONG_OTP).getStatus());

        assertThat(statuses).containsOnly(400);
        assertThat(attempts(challenge)).isEqualTo(MAX_ATTEMPTS);
        assertThat(consumed(challenge)).isTrue();
        assertThat(verifyOtp(user, OTP).getStatus()).isEqualTo(400);
    }

    // ── single use, expiry, ownership ───────────────────────────────────────

    @Test
    void correctCodeThenTokenChangesThePasswordExactlyOnce() throws Exception {
        User user = user(User.Role.CUSTOMER);
        long challenge = challenge(user, OTP, 600);

        String token = resetToken(verifyOtp(user, OTP));
        assertThat(resetWithToken(user, token, NEW_PASSWORD).getStatus()).isEqualTo(200);
        assertPassword(user, NEW_PASSWORD);
        assertThat(consumed(challenge)).isTrue();

        assertThat(resetWithToken(user, token, "Synthetic-Third-3!").getStatus()).isEqualTo(400);
        assertThat(resetWithOtp(user, OTP).getStatus()).isEqualTo(400);
        assertPassword(user, NEW_PASSWORD);
    }

    @Test
    void codeCannotBeVerifiedTwice() throws Exception {
        User user = user(User.Role.CUSTOMER);
        challenge(user, OTP, 600);

        String token = resetToken(verifyOtp(user, OTP));
        assertThat(verifyOtp(user, OTP).getStatus()).isEqualTo(400);
        assertThat(resetWithOtp(user, OTP).getStatus()).isEqualTo(400);

        // The legitimate holder of the token is not harmed by the replay.
        assertThat(resetWithToken(user, token, NEW_PASSWORD).getStatus()).isEqualTo(200);
    }

    @Test
    void parallelCorrectCodesGiveOneSuccessfulVerification() throws Exception {
        User user = user(User.Role.CUSTOMER);
        challenge(user, OTP, 600);

        List<Integer> statuses = inParallel(8, i -> () -> verifyOtp(user, OTP).getStatus());

        assertThat(statuses.stream().filter(s -> s == 200)).hasSize(1);
        assertThat(statuses.stream().filter(s -> s == 400)).hasSize(7);
    }

    @Test
    void parallelResetsWithOneTokenGiveOneSuccessfulReset() throws Exception {
        User user = user(User.Role.CUSTOMER);
        challenge(user, OTP, 600);
        String token = resetToken(verifyOtp(user, OTP));

        List<Integer> statuses = inParallel(8,
                i -> () -> resetWithToken(user, token, "Synthetic-Par-" + i + "!").getStatus());

        assertThat(statuses.stream().filter(s -> s == 200)).hasSize(1);
        assertThat(statuses.stream().filter(s -> s == 400)).hasSize(7);
    }

    @Test
    void expiredChallengeIsRejectedEverywhere() throws Exception {
        User user = user(User.Role.CUSTOMER);
        challenge(user, OTP, -5);

        assertThat(verifyOtp(user, OTP).getStatus()).isEqualTo(400);
        assertThat(resetWithOtp(user, OTP).getStatus()).isEqualTo(400);
        assertPassword(user, OLD_PASSWORD);
    }

    @Test
    void anotherAccountCannotUseTheChallenge() throws Exception {
        User owner = user(User.Role.CUSTOMER);
        User other = user(User.Role.CUSTOMER);
        challenge(owner, OTP, 600);

        assertThat(verifyOtp(other, OTP).getStatus()).isEqualTo(400);
        assertThat(resetWithOtp(other, OTP).getStatus()).isEqualTo(400);

        String token = resetToken(verifyOtp(owner, OTP));
        assertThat(resetWithToken(other, token, NEW_PASSWORD).getStatus()).isEqualTo(400);
        assertPassword(other, OLD_PASSWORD);
        assertPassword(owner, OLD_PASSWORD);
    }

    // ── issue and resend ────────────────────────────────────────────────────

    @Test
    void resendInvalidatesThePreviousChallenge() throws Exception {
        User user = user(User.Role.CUSTOMER);
        requestOtp(user.getEmail(), "CUSTOMER");
        String first = lastSentOtp(user);
        jdbc.update("UPDATE password_reset_otps SET last_sent_at = ? WHERE user_id = ?",
                Timestamp.from(Instant.now().minusSeconds(120)), user.getId());
        clearInvocations(email);
        requestOtp(user.getEmail(), "CUSTOMER");
        String second = lastSentOtp(user);
        assertThat(second).isNotEqualTo(first);

        assertThat(verifyOtp(user, first).getStatus()).isEqualTo(400);
        assertThat(verifyOtp(user, second).getStatus()).isEqualTo(200);
    }

    @Test
    void parallelRequestsLeaveOneActiveChallenge() throws Exception {
        User user = user(User.Role.CUSTOMER);

        inParallel(6, i -> () -> requestOtp(user.getEmail(), "CUSTOMER").getStatus());

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM password_reset_otps WHERE user_id = ? AND consumed_at IS NULL",
                Integer.class, user.getId())).isEqualTo(1);
    }

    @Test
    void oneAccountCanOnlyBeIssuedFiveChallengesPerHour() throws Exception {
        User target = user(User.Role.CUSTOMER);
        User bystander = user(User.Role.CUSTOMER);

        for (int i = 0; i < 8; i++) {
            requestOtp(target.getEmail(), "CUSTOMER");
            jdbc.update("UPDATE password_reset_otps SET last_sent_at = ? WHERE user_id = ?",
                    Timestamp.from(Instant.now().minusSeconds(120)), target.getId());
        }
        requestOtp(bystander.getEmail(), "CUSTOMER");

        assertThat(challengeCount(target)).isEqualTo(5);
        assertThat(challengeCount(bystander)).isEqualTo(1);
    }

    // ── no account disclosure ───────────────────────────────────────────────

    @Test
    void requestResponseIsTheSameWhateverTheAccountState() throws Exception {
        User known = user(User.Role.CUSTOMER);
        User disabled = user(User.Role.CUSTOMER);
        jdbc.update("UPDATE users SET enabled = FALSE WHERE id = ?", disabled.getId());
        String unknown = "nobody-" + UUID.randomUUID() + "@reset.test";

        List<MockHttpServletResponse> responses = List.of(
                requestOtp(known.getEmail(), "CUSTOMER"),
                requestOtp(known.getEmail(), "CUSTOMER"),   // inside the resend cooldown
                requestOtp(known.getEmail(), "ADMIN"),      // wrong portal
                requestOtp(disabled.getEmail(), "CUSTOMER"),
                requestOtp(unknown, "CUSTOMER"));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsOnly(200);
        List<Map<String, Object>> bodies = new ArrayList<>();
        for (MockHttpServletResponse r : responses) {
            Map<String, Object> data = json.convertValue(json.readTree(r.getContentAsString()).path("data"), Map.class);
            data.remove("email");       // echoes only what the caller typed
            data.remove("maskedEmail");
            bodies.add(data);
        }
        assertThat(bodies).containsOnly(bodies.get(0));
        verify(email, after(500).never()).sendPasswordResetOtp(eq(disabled.getEmail()), any(), any(), anyInt());
        verify(email, never()).sendPasswordResetOtp(eq(unknown), any(), any(), anyInt());
        assertThat(challengeCount(known)).isEqualTo(1);
    }

    @Test
    void mailFailureDoesNotRevealThatTheAccountExists() throws Exception {
        User user = user(User.Role.CUSTOMER);
        doThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "smtp down"))
                .when(email).sendPasswordResetOtp(anyString(), any(), anyString(), anyInt());

        assertThat(requestOtp(user.getEmail(), "CUSTOMER").getStatus()).isEqualTo(200);
    }

    @Test
    void verifyFailureMessageIsTheSameWithAndWithoutAChallenge() throws Exception {
        User withChallenge = user(User.Role.CUSTOMER);
        User exhausted = user(User.Role.CUSTOMER);
        User expired = user(User.Role.CUSTOMER);
        User without = user(User.Role.CUSTOMER);
        challenge(withChallenge, OTP, 600);
        challenge(expired, OTP, -5);
        challenge(exhausted, OTP, 600);
        for (int i = 0; i < MAX_ATTEMPTS; i++) verifyOtp(exhausted, WRONG_OTP);

        List<String> messages = new ArrayList<>();
        for (User u : List.of(withChallenge, exhausted, expired, without)) {
            MockHttpServletResponse r = verifyOtp(u, WRONG_OTP);
            assertThat(r.getStatus()).isEqualTo(400);
            messages.add(json.readTree(r.getContentAsString()).path("message").asText());
        }
        assertThat(messages).containsOnly(messages.get(0));
    }

    // ── per-IP throttle without a global lockout ────────────────────────────

    @Test
    void oneAddressIsThrottledWithoutAffectingOthersOrLogin() throws Exception {
        User user = user(User.Role.CUSTOMER);
        List<Integer> attacker = new ArrayList<>();
        for (int i = 0; i < 35; i++) {
            attacker.add(send(VERIFY, body("nobody@reset.test", "CUSTOMER", Map.of("otp", WRONG_OTP)), "203.0.113.7", null).getStatus());
        }
        assertThat(attacker).contains(429);
        assertThat(attacker.subList(0, 20)).containsOnly(400);

        challenge(user, OTP, 600);
        assertThat(send(VERIFY, body(user.getEmail(), "CUSTOMER", Map.of("otp", OTP)), "203.0.113.8", null).getStatus())
                .isEqualTo(200);
        assertThat(send("/auth/login", Map.of("email", user.getEmail(), "password", OLD_PASSWORD), "203.0.113.7", null).getStatus())
                .isEqualTo(200);
    }

    @Test
    void encodedPathDoesNotSkipTheThrottle() throws Exception {
        List<Integer> statuses = new ArrayList<>();
        for (int i = 0; i < 35; i++) {
            statuses.add(mvc.perform(post(URI.create("/auth/forgot%2Dpassword/verify-otp"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(body("nobody@reset.test", "CUSTOMER", Map.of("otp", WRONG_OTP))))
                    .with(r -> { r.setRemoteAddr("203.0.113.9"); return r; })).andReturn().getResponse().getStatus());
        }
        assertThat(statuses).contains(400, 429);
    }

    @Test
    void sharedProxyAddressIsNotTreatedAsOneClient() throws Exception {
        for (int i = 0; i < 35; i++) {
            assertThat(send(VERIFY, body("nobody@reset.test", "CUSTOMER", Map.of("otp", WRONG_OTP)),
                    "10.0.0.1", "198.51.100." + i).getStatus()).isEqualTo(400);
        }
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private User user(User.Role role) {
        return users.saveAndFlush(User.builder()
                .email("reset-" + UUID.randomUUID() + "@reset.test")
                .passwordHash(encoder.encode(OLD_PASSWORD))
                .firstName("Synthetic").lastName("User").role(role)
                .authProvider(User.AuthProvider.LOCAL).enabled(true).build());
    }

    private long challenge(User user, String otp, long expiresInSeconds) {
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO password_reset_otps
                  (user_id, email, portal_role, otp_hash, purpose, expires_at, attempts, max_attempts, created_at, last_sent_at)
                VALUES (?, ?, ?, ?, 'PASSWORD_RESET', ?, 0, ?, ?, ?)""",
                user.getId(), user.getEmail(), user.getRole().name(), encoder.encode(otp),
                Timestamp.from(now.plusSeconds(expiresInSeconds)), MAX_ATTEMPTS, Timestamp.from(now), Timestamp.from(now));
        return jdbc.queryForObject("SELECT MAX(id) FROM password_reset_otps WHERE user_id = ?", Long.class, user.getId());
    }

    private int attempts(long id) {
        return jdbc.queryForObject("SELECT attempts FROM password_reset_otps WHERE id = ?", Integer.class, id);
    }

    private boolean consumed(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM password_reset_otps WHERE id = ? AND consumed_at IS NOT NULL",
                Integer.class, id) == 1;
    }

    private int challengeCount(User user) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM password_reset_otps WHERE user_id = ?", Integer.class, user.getId());
    }

    private void assertPassword(User user, String expected) {
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, user.getId());
        assertThat(encoder.matches(expected, hash)).as("stored password is the expected one").isTrue();
    }

    private String lastSentOtp(User user) {
        ArgumentCaptor<String> otp = ArgumentCaptor.forClass(String.class);
        verify(email, timeout(3000).atLeastOnce())
                .sendPasswordResetOtp(eq(user.getEmail()), any(), otp.capture(), anyInt());
        return otp.getValue();
    }

    private String resetToken(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(200);
        JsonNode token = json.readTree(response.getContentAsString()).path("data").path("resetToken");
        assertThat(token.isTextual()).isTrue();
        return token.asText();
    }

    private MockHttpServletResponse requestOtp(String address, String role) throws Exception {
        return send(REQUEST, body(address, role, Map.of()), "127.0.0.1", null);
    }

    private MockHttpServletResponse verifyOtp(User user, String otp) throws Exception {
        return send(VERIFY, body(user.getEmail(), user.getRole().name(), Map.of("otp", otp)), "127.0.0.1", null);
    }

    private MockHttpServletResponse resetWithOtp(User user, String otp) throws Exception {
        return send(RESET, body(user.getEmail(), user.getRole().name(),
                Map.of("otp", otp, "newPassword", NEW_PASSWORD, "confirmPassword", NEW_PASSWORD)), "127.0.0.1", null);
    }

    private MockHttpServletResponse resetWithToken(User user, String token, String password) throws Exception {
        return send(RESET, body(user.getEmail(), user.getRole().name(),
                Map.of("resetToken", token, "newPassword", password, "confirmPassword", password)), "127.0.0.1", null);
    }

    private static Map<String, Object> body(String address, String role, Map<String, Object> extra) {
        Map<String, Object> body = new java.util.HashMap<>(extra);
        body.put("email", address);
        body.put("portalRole", role);
        return body;
    }

    private MockHttpServletResponse send(String path, Map<String, ?> body, String ip, String forwardedFor) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))
                .with(r -> { r.setRemoteAddr(ip); return r; });
        if (forwardedFor != null) request.header("X-Forwarded-For", forwardedFor);
        return mvc.perform(request).andReturn().getResponse();
    }

    static <T> List<T> inParallel(int threads, IntFunction<Callable<T>> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CyclicBarrier start = new CyclicBarrier(threads);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<T> call = task.apply(i);
                futures.add(pool.submit(() -> { start.await(); return call.call(); }));
            }
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) results.add(f.get());
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
