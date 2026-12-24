package com.securecommerce.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.security.service.RateLimiterService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sprint 26 — Real HTTP Full-Stack API Contract Integration Tests.
 *
 * Uses SpringBootTest.WebEnvironment.RANDOM_PORT + TestRestTemplate over real TCP
 * against the isolated H2 PostgreSQL-mode test database (guarded by DatabaseIsolationGuard).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class Sprint26FullStackApiContractIntegrationTest {

    @Autowired private TestRestTemplate restTemplate;
    @Autowired private DataSource dataSource;
    @Autowired private Environment environment;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private RateLimiterService rateLimiterService;

    private String isolatedUrl;

    @BeforeEach
    void verifyIsolation() {
        isolatedUrl = DatabaseIsolationGuard.assertIsolatedTestDatabase(dataSource, environment);
        rateLimiterService.resetAll();
    }

    @Test
    void databaseIsolationGuardProvesInMemoryTestDatabase() {
        assertThat(isolatedUrl).startsWith("jdbc:h2:mem:");
        assertThat(isolatedUrl.toLowerCase()).doesNotContain("securecommerce");
    }

    @Test
    void fullHttpAuthProductCartCheckoutOrderAndRbacContracts() throws Exception {
        String uniq = UUID.randomUUID().toString().substring(0, 8);
        String custEmail = "s26_cust_" + uniq + "@shopivo.test";
        String sellerEmail = "s26_seller_" + uniq + "@shopivo.test";
        String pass = "Sprint26!Pass123";

        // 1. Register Customer -> 201 Created with ApiResponse<AuthResponse> contract
        ResponseEntity<String> regRes = restTemplate.postForEntity("/auth/register",
                Map.of("firstName", "S26", "lastName", "Customer", "email", custEmail, "password", pass, "role", "CUSTOMER"),
                String.class);
        assertThat(regRes.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode regJson = objectMapper.readTree(regRes.getBody());
        assertThat(regJson.path("success").asBoolean()).isTrue();
        String custToken = regJson.path("data").path("accessToken").asText();
        if (custToken.isBlank()) custToken = regJson.path("data").path("token").asText();
        assertThat(custToken).isNotBlank();

        // 2. Invalid Login -> 401 Unauthorized with ApiError contract
        ResponseEntity<String> badLogin = restTemplate.postForEntity("/auth/login",
                Map.of("email", custEmail, "password", "WrongPassword1!"),
                String.class);
        assertThat(badLogin.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // 3. Authenticated /api/auth/me -> 200 OK
        HttpHeaders custHeaders = bearer(custToken);
        ResponseEntity<String> meRes = restTemplate.exchange("/auth/me", HttpMethod.GET, new HttpEntity<>(custHeaders), String.class);
        assertThat(meRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(meRes.getBody()).path("data").path("email").asText()).isEqualTo(custEmail);

        // 4. Product & Category Public API Contract -> 200 OK
        ResponseEntity<String> prodRes = restTemplate.getForEntity("/products?page=0&size=10", String.class);
        assertThat(prodRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(prodRes.getBody()).path("data").path("content").isArray()).isTrue();

        ResponseEntity<String> catRes = restTemplate.getForEntity("/categories", String.class);
        assertThat(catRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(catRes.getBody()).path("data").isArray()).isTrue();

        // 5. Cart API Contract (Customer) -> 200 OK, invalid item -> 400 Bad Request
        ResponseEntity<String> cartRes = restTemplate.exchange("/cart", HttpMethod.GET, new HttpEntity<>(custHeaders), String.class);
        assertThat(cartRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(cartRes.getBody()).path("data").path("items").isArray()).isTrue();

        ResponseEntity<String> badCart = restTemplate.exchange("/cart/items", HttpMethod.POST,
                new HttpEntity<>(Map.of("quantity", -5), custHeaders), String.class);
        assertThat(badCart.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // 6. Checkout Validation Contract -> missing addressId rejected 400 Bad Request
        ResponseEntity<String> badOrder = restTemplate.exchange("/orders", HttpMethod.POST,
                new HttpEntity<>(Map.of(), custHeaders), String.class);
        assertThat(badOrder.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<String> myOrders = restTemplate.exchange("/orders/mine", HttpMethod.GET,
                new HttpEntity<>(custHeaders), String.class);
        assertThat(myOrders.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(myOrders.getBody()).path("data").isArray()).isTrue();

        // 7. RBAC Contract: Customer blocked from Seller & Admin endpoints -> 403 Forbidden
        ResponseEntity<String> custToAdmin = restTemplate.exchange("/admin/fraud/overview", HttpMethod.GET,
                new HttpEntity<>(custHeaders), String.class);
        assertThat(custToAdmin.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        ResponseEntity<String> custToSeller = restTemplate.exchange("/seller/products", HttpMethod.GET,
                new HttpEntity<>(custHeaders), String.class);
        assertThat(custToSeller.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // 8. Register Seller & verify Seller can access Seller routes but NOT Admin routes
        ResponseEntity<String> regSeller = restTemplate.postForEntity("/auth/register",
                Map.of("firstName", "S26", "lastName", "Seller", "email", sellerEmail, "password", pass, "role", "SELLER"),
                String.class);
        assertThat(regSeller.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode sellerJson = objectMapper.readTree(regSeller.getBody());
        String sellerToken = sellerJson.path("data").path("accessToken").asText();
        if (sellerToken.isBlank()) sellerToken = sellerJson.path("data").path("token").asText();

        HttpHeaders sellerHeaders = bearer(sellerToken);
        ResponseEntity<String> sellerProds = restTemplate.exchange("/seller/products", HttpMethod.GET,
                new HttpEntity<>(sellerHeaders), String.class);
        assertThat(sellerProds.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> sellerToAdmin = restTemplate.exchange("/admin/fraud/overview", HttpMethod.GET,
                new HttpEntity<>(sellerHeaders), String.class);
        assertThat(sellerToAdmin.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // 9. Unauthenticated Admin check -> 401 Unauthorized
        ResponseEntity<String> unauthAdmin = restTemplate.getForEntity("/admin/fraud/deployment-readiness/overview", String.class);
        assertThat(unauthAdmin.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private HttpHeaders bearer(String token) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.setBearerAuth(token);
        return h;
    }
}
