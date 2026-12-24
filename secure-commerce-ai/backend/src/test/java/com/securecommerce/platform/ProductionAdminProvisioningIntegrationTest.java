package com.securecommerce.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.config.ProductionAdminProvisioning;
import com.securecommerce.platform.mail.service.EmailService;
import com.securecommerce.platform.security.service.RateLimiterService;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class ProductionAdminProvisioningIntegrationTest {

    @Autowired private ApplicationContext context;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private PasswordEncoder encoder;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private RateLimiterService rateLimiter;
    @MockitoBean private EmailService email;

    private List<Long> parkedAdmins;

    /** The in-memory database is shared between test classes: start from "no usable administrator". */
    @BeforeEach
    void parkOtherAdmins() {
        rateLimiter.resetAll();
        parkedAdmins = jdbc.queryForList("SELECT id FROM users WHERE role = 'ADMIN' AND enabled = TRUE", Long.class);
        parkedAdmins.forEach(id -> jdbc.update("UPDATE users SET enabled = FALSE WHERE id = ?", id));
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM password_reset_otps WHERE email LIKE '%@provision.test'");
        jdbc.update("UPDATE users SET enabled = FALSE, email = CONCAT('retired-', id, '@provision.test') " +
                "WHERE email LIKE '%@provision.test' OR email = ?", ShippedDemoCredentials.ADMIN_EMAIL);
        parkedAdmins.forEach(id -> jdbc.update("UPDATE users SET enabled = TRUE WHERE id = ?", id));
    }

    @Test
    void demoAdministratorStillWorksOutsideProduction() throws Exception {
        user(ShippedDemoCredentials.ADMIN_EMAIL, User.Role.ADMIN, ShippedDemoCredentials.adminHash());

        assertThat(context.getBeansOfType(ProductionAdminProvisioning.class)).isEmpty();
        assertThat(loginStatus(ShippedDemoCredentials.ADMIN_EMAIL, ShippedDemoCredentials.adminPassword())).isEqualTo(200);
    }

    @Test
    void shippedPasswordStopsWorkingInProduction() throws Exception {
        User admin = user(ShippedDemoCredentials.ADMIN_EMAIL, User.Role.ADMIN, ShippedDemoCredentials.adminHash());
        User seller = user(address(), User.Role.SELLER, ShippedDemoCredentials.adminHash());

        provision("");

        for (User u : List.of(admin, seller)) {
            assertThat(enabled(u)).isFalse();
            assertThat(hash(u).equals(ShippedDemoCredentials.adminHash())).as("still the shipped hash").isFalse();
            assertThat(encoder.matches(ShippedDemoCredentials.adminPassword(), hash(u))).as("shipped password matches").isFalse();
        }
        assertThat(loginStatus(admin.getEmail(), ShippedDemoCredentials.adminPassword())).isNotEqualTo(200);
        assertThat(usableAdmins()).isZero();
    }

    @Test
    void accountsWithTheirOwnPasswordAreUntouched() {
        // Same address as the demo administrator, but a password its owner chose.
        User admin = user(ShippedDemoCredentials.ADMIN_EMAIL, User.Role.ADMIN, encoder.encode("Owner-Chosen-1!"));
        User customer = user(address(), User.Role.CUSTOMER, encoder.encode("Owner-Chosen-2!"));
        String adminHash = hash(admin);
        String customerHash = hash(customer);

        provision(address());

        assertThat(enabled(admin)).isTrue();
        assertThat(enabled(customer)).isTrue();
        assertThat(hash(admin).equals(adminHash) && hash(customer).equals(customerHash)).isTrue();
        assertThat(usableAdmins()).as("a usable administrator exists, so none is added").isEqualTo(1);
    }

    @Test
    void bootstrapCreatesOneAdministratorOnceWithoutDisclosingACredential(CapturedOutput output) {
        String address = address();

        provision(address);

        User created = users.findByEmail(address).orElseThrow();
        assertThat(created.getRole()).isEqualTo(User.Role.ADMIN);
        assertThat(created.isEnabled()).isTrue();
        assertThat(encoder.matches(ShippedDemoCredentials.adminPassword(), created.getPasswordHash())).isFalse();
        assertThat(output.getAll().contains(created.getPasswordHash())).as("hash appears in output").isFalse();
        assertThat(output.getAll()).doesNotContain(address);

        provision(address);
        provision(address());

        assertThat(hash(created).equals(created.getPasswordHash())).as("credential unchanged on restart").isTrue();
        assertThat(usableAdmins()).isEqualTo(1);
    }

    @Test
    void bootstrapNeverPromotesAnExistingCustomer() {
        User customer = user(address(), User.Role.CUSTOMER, encoder.encode("Owner-Chosen-3!"));

        provision(customer.getEmail());

        assertThat(users.findByEmail(customer.getEmail()).orElseThrow().getRole()).isEqualTo(User.Role.CUSTOMER);
        assertThat(usableAdmins()).isZero();
    }

    @Test
    void demoAddressCanBeBootstrappedButNotWithTheDemoPassword() throws Exception {
        User admin = user(ShippedDemoCredentials.ADMIN_EMAIL, User.Role.ADMIN, ShippedDemoCredentials.adminHash());

        provision(ShippedDemoCredentials.ADMIN_EMAIL);

        assertThat(enabled(admin)).isTrue();
        assertThat(loginStatus(admin.getEmail(), ShippedDemoCredentials.adminPassword())).isNotEqualTo(200);
    }

    @Test
    void invitedAdministratorSetsAPasswordByEmailAndCanThenAdminister() throws Exception {
        when(email.isConfigured()).thenReturn(true);
        String address = address();
        String password = "Chosen-By-Admin-4!";
        provision(address);

        assertThat(send("/auth/forgot-password/request-otp", Map.of("email", address, "portalRole", "ADMIN")).getStatus()).isEqualTo(200);
        ArgumentCaptor<String> otp = ArgumentCaptor.forClass(String.class);
        verify(email, timeout(3000)).sendPasswordResetOtp(eq(address), any(), otp.capture(), anyInt());
        String token = data(send("/auth/forgot-password/verify-otp",
                Map.of("email", address, "portalRole", "ADMIN", "otp", otp.getValue()))).path("resetToken").asText();
        assertThat(send("/auth/forgot-password/reset", Map.of("email", address, "portalRole", "ADMIN",
                "resetToken", token, "newPassword", password, "confirmPassword", password)).getStatus()).isEqualTo(200);

        String customer = address();
        user(customer, User.Role.CUSTOMER, encoder.encode(password));
        assertThat(adminUsersStatus(address, password)).isEqualTo(200);
        assertThat(adminUsersStatus(customer, password)).isEqualTo(403);
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private void provision(String bootstrapEmail) {
        new ProductionAdminProvisioning(jdbc, users, encoder, bootstrapEmail).afterSingletonsInstantiated();
    }

    private static String address() {
        return "p-" + UUID.randomUUID() + "@provision.test";
    }

    private User user(String address, User.Role role, String hash) {
        return users.saveAndFlush(User.builder().email(address).passwordHash(hash).firstName("Synthetic").lastName("User")
                .role(role).authProvider(User.AuthProvider.LOCAL).enabled(true).build());
    }

    private String hash(User u) {
        return jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, u.getId());
    }

    private boolean enabled(User u) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT enabled FROM users WHERE id = ?", Boolean.class, u.getId()));
    }

    private int usableAdmins() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND enabled = TRUE", Integer.class);
    }

    private int loginStatus(String address, String password) throws Exception {
        return send("/auth/login", Map.of("email", address, "password", password)).getStatus();
    }

    private int adminUsersStatus(String address, String password) throws Exception {
        String token = data(send("/auth/login", Map.of("email", address, "password", password))).path("accessToken").asText();
        return mvc.perform(get("/admin/users").header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus();
    }

    private JsonNode data(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString()).path("data");
    }

    private MockHttpServletResponse send(String path, Map<String, ?> body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andReturn().getResponse();
    }
}
