package com.securecommerce.platform.config;

import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps demo credentials out of production and provisions the first real administrator.
 *
 * Flyway runs the demo seed migrations in every environment, and those migrations are already
 * distributed, so they cannot be edited. Instead, before the web server accepts its first request:
 *
 * 1. Any account whose password hash is byte-for-byte one that ships in this application's SQL files
 *    is disabled and given an unknown password. Hashes are salted, so an exact match means the
 *    published password was never changed; an account with its own password can never match.
 * 2. If no enabled administrator exists and app.admin.bootstrap-email is set, one is created with an
 *    unknown random password. Its owner chooses the first password through the Admin portal's
 *    "Forgot password" email flow, so no initial credential exists to be stored, logged or shared.
 */
@Slf4j
@Component
@Profile("prod")
public class ProductionAdminProvisioning implements SmartInitializingSingleton {

    private static final Pattern BCRYPT_HASH = Pattern.compile("\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}");

    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final String bootstrapEmail;

    public ProductionAdminProvisioning(JdbcTemplate jdbc, UserRepository users, PasswordEncoder encoder,
                                       @Value("${app.admin.bootstrap-email:}") String bootstrapEmail) {
        this.jdbc = jdbc;
        this.users = users;
        this.encoder = encoder;
        this.bootstrapEmail = bootstrapEmail.trim().toLowerCase(Locale.ROOT);
    }

    @Override
    public void afterSingletonsInstantiated() {
        disableShippedCredentials();
        bootstrapFirstAdministrator();
    }

    private void disableShippedCredentials() {
        String unknownPassword = unknownPasswordHash();
        int disabled = 0;
        for (String shippedHash : shippedPasswordHashes()) {
            disabled += jdbc.update(
                    "UPDATE users SET enabled = FALSE, password_hash = ?, updated_at = CURRENT_TIMESTAMP WHERE password_hash = ?",
                    unknownPassword, shippedHash);
        }
        if (disabled > 0) {
            log.warn("Disabled {} account(s) that still used a published demo password.", disabled);
        }
    }

    private void bootstrapFirstAdministrator() {
        if (users.countByRoleAndEnabled(User.Role.ADMIN, true) > 0) {
            return;
        }
        if (bootstrapEmail.isEmpty()) {
            log.warn("No enabled administrator exists. Set ADMIN_BOOTSTRAP_EMAIL and restart to provision one.");
            return;
        }

        Optional<User> existing = users.findByEmail(bootstrapEmail);
        if (existing.isPresent() && existing.get().getRole() != User.Role.ADMIN) {
            log.error("ADMIN_BOOTSTRAP_EMAIL belongs to an existing non-administrator account. No administrator was provisioned.");
            return;
        }

        User admin = existing.orElseGet(() -> User.builder()
                .email(bootstrapEmail).firstName("Platform").lastName("Administrator")
                .role(User.Role.ADMIN).authProvider(User.AuthProvider.LOCAL).build());
        admin.setPasswordHash(unknownPasswordHash());
        admin.setEnabled(true);
        try {
            users.saveAndFlush(admin);
            log.warn("Provisioned the first administrator. Its owner must set a password through the Admin portal's Forgot Password flow.");
        } catch (DataIntegrityViolationException e) {
            log.info("Another instance has already provisioned the first administrator.");
        }
    }

    /** A valid hash of a value that is discarded here, so nobody can sign in with it. */
    private String unknownPasswordHash() {
        return encoder.encode(UUID.randomUUID().toString() + UUID.randomUUID().toString().substring(0, 32));
    }

    private static Set<String> shippedPasswordHashes() {
        Set<String> hashes = new TreeSet<>();
        try {
            for (Resource sql : new PathMatchingResourcePatternResolver().getResources("classpath*:db/**/*.sql")) {
                Matcher matcher = BCRYPT_HASH.matcher(sql.getContentAsString(StandardCharsets.UTF_8));
                while (matcher.find()) {
                    hashes.add(matcher.group());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the bundled SQL files to find published demo credentials", e);
        }
        if (hashes.isEmpty()) {
            throw new IllegalStateException("PROD GUARD ABORT: the bundled demo credentials could not be identified.");
        }
        return hashes;
    }
}
