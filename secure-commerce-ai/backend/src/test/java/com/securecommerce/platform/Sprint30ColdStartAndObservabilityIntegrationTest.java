package com.securecommerce.platform;

import com.securecommerce.platform.cart.repository.CartRepository;
import com.securecommerce.platform.cart.service.CartService;
import com.securecommerce.platform.config.CorrelationIdFilter;
import com.securecommerce.platform.security.util.JwtUtil;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Sprint 30 — Cold-Start Cart Reliability, Correlation IDs, Health & Metrics Security Tests.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class Sprint30ColdStartAndObservabilityIntegrationTest {

    @Autowired private DataSource dataSource;
    @Autowired private Environment environment;
    @Autowired private TestRestTemplate restTemplate;
    @Autowired private UserRepository userRepository;
    @Autowired private CartRepository cartRepository;
    @Autowired private CartService cartService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtil jwtUtil;

    private String uniq;

    @BeforeEach
    void verifyIsolation() {
        DatabaseIsolationGuard.assertIsolatedTestDatabase(dataSource, environment);
        uniq = UUID.randomUUID().toString().substring(0, 8);
    }

    private User createUser(String prefix, User.Role role) {
        return userRepository.save(User.builder()
                .email(prefix + "_" + uniq + "_" + UUID.randomUUID().toString().substring(0, 4) + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Sprint30!Pass123"))
                .firstName("S30")
                .lastName(role.name())
                .role(role)
                .enabled(true)
                .build());
    }

    @Test
    void concurrentColdStartGetCartRequestsSucceedWithout409AndCreateSingleCart() throws Exception {
        User customer = createUser("s30_cold_cust", User.Role.CUSTOMER);
        String token = jwtUtil.generateToken(customer.getId(), customer.getRole().name());

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpStatusCode>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                HttpHeaders headers = new HttpHeaders();
                headers.setBearerAuth(token);
                return restTemplate.exchange("/cart", HttpMethod.GET, new HttpEntity<>(headers), String.class).getStatusCode();
            }));
        }
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();

        for (Future<HttpStatusCode> f : futures) {
            assertThat(f.get(10, TimeUnit.SECONDS)).isEqualTo(HttpStatus.OK);
        }
        pool.shutdown();

        assertThat(cartRepository.findByUserId(customer.getId())).isPresent();
        assertThatThrownBy(() -> cartService.getCart(99999999L))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void correlationIdFilterValidatesGeneratesAndPropagatesSafeHeader() {
        // 1. Missing header -> generates corr-*
        ResponseEntity<String> missingRes = restTemplate.getForEntity("/products?page=0&size=5", String.class);
        assertThat(missingRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        String generated = missingRes.getHeaders().getFirst(CorrelationIdFilter.CORRELATION_HEADER);
        assertThat(generated).isNotBlank().startsWith("corr-");

        // 2. Valid inbound header -> echoed back
        HttpHeaders validHeaders = new HttpHeaders();
        validHeaders.set(CorrelationIdFilter.CORRELATION_HEADER, "s30-trace-abc12345");
        ResponseEntity<String> validRes = restTemplate.exchange(
                "/products?page=0&size=5", HttpMethod.GET, new HttpEntity<>(validHeaders), String.class);
        assertThat(validRes.getHeaders().getFirst(CorrelationIdFilter.CORRELATION_HEADER))
                .isEqualTo("s30-trace-abc12345");

        // 3. Invalid/unsafe inbound header -> replaced with safe corr-*
        HttpHeaders badHeaders = new HttpHeaders();
        badHeaders.set(CorrelationIdFilter.CORRELATION_HEADER, "<script>alert(1)</script>");
        ResponseEntity<String> badRes = restTemplate.exchange(
                "/products?page=0&size=5", HttpMethod.GET, new HttpEntity<>(badHeaders), String.class);
        String sanitized = badRes.getHeaders().getFirst(CorrelationIdFilter.CORRELATION_HEADER);
        assertThat(sanitized).startsWith("corr-").doesNotContain("<script>");
    }

    @Test
    void healthEndpointIsSafeAndMetricsAreAdminOnly() {
        ResponseEntity<String> health = restTemplate.getForEntity("/actuator/health", String.class);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(health.getBody()).contains("\"status\":\"UP\"");
        assertThat(health.getBody()).doesNotContain("jdbc:", "password", "secret", "JWT_SECRET");

        // Unauthenticated metrics -> 401
        ResponseEntity<String> unauthMetrics = restTemplate.getForEntity("/actuator/metrics", String.class);
        assertThat(unauthMetrics.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // Customer metrics -> 403
        User cust = createUser("s30_m_cust", User.Role.CUSTOMER);
        HttpHeaders custHeaders = new HttpHeaders();
        custHeaders.setBearerAuth(jwtUtil.generateToken(cust.getId(), cust.getRole().name()));
        ResponseEntity<String> custMetrics = restTemplate.exchange(
                "/actuator/metrics", HttpMethod.GET, new HttpEntity<>(custHeaders), String.class);
        assertThat(custMetrics.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // Admin metrics -> 200
        User admin = createUser("s30_m_admin", User.Role.ADMIN);
        HttpHeaders adminHeaders = new HttpHeaders();
        adminHeaders.setBearerAuth(jwtUtil.generateToken(admin.getId(), admin.getRole().name()));
        ResponseEntity<String> adminMetrics = restTemplate.exchange(
                "/actuator/metrics", HttpMethod.GET, new HttpEntity<>(adminHeaders), String.class);
        assertThat(adminMetrics.getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
