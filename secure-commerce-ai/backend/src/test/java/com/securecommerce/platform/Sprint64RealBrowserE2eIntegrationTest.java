package com.securecommerce.platform;

import com.securecommerce.platform.security.util.JwtUtil;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class Sprint64RealBrowserE2eIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtUtil jwtUtil;

    @Test
    void realBrowserToRealBackendFraudNetworkE2ePasses() throws Exception {
        User admin = userRepository.findByEmail("s64_admin@shopivo.test").orElseGet(() ->
                userRepository.save(User.builder()
                        .email("s64_admin@shopivo.test")
                        .passwordHash(passwordEncoder.encode("Sprint64!Admin123"))
                        .firstName("Sprint64")
                        .lastName("Admin")
                        .role(User.Role.ADMIN)
                        .enabled(true)
                        .build())
        );

        User customer = userRepository.findByEmail("s64_cust@shopivo.test").orElseGet(() ->
                userRepository.save(User.builder()
                        .email("s64_cust@shopivo.test")
                        .passwordHash(passwordEncoder.encode("Sprint64!Cust123"))
                        .firstName("Sprint64")
                        .lastName("Customer")
                        .role(User.Role.CUSTOMER)
                        .enabled(true)
                        .build())
        );

        String adminToken = jwtUtil.generateToken(admin.getId(), admin.getRole().name());
        String customerToken = jwtUtil.generateToken(customer.getId(), customer.getRole().name());
        String backendApiUrl = "http://127.0.0.1:" + port + "/api";

        boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");
        ProcessBuilder pb = isWindows
                ? new ProcessBuilder("cmd.exe", "/c", "npx playwright test e2e/sprint64-real-backend.spec.js --reporter=list --timeout=90000")
                : new ProcessBuilder("sh", "-c", "npx playwright test e2e/sprint64-real-backend.spec.js --reporter=list --timeout=90000");

        File frontendDir = new File("../frontend").getCanonicalFile();
        pb.directory(frontendDir);
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        env.put("S64_BACKEND_URL", backendApiUrl);
        env.put("S64_ADMIN_TOKEN", adminToken);
        env.put("S64_CUSTOMER_TOKEN", customerToken);

        Process proc = pb.start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append(System.lineSeparator());
                System.out.println("[PLAYWRIGHT-REAL-BACKEND] " + line);
            }
        }

        boolean finished = proc.waitFor(180, TimeUnit.SECONDS);
        if (!finished) {
            proc.destroyForcibly();
        }
        assertThat(finished).as("Playwright real-backend run should finish within 180s").isTrue();
        assertThat(proc.exitValue()).as("Playwright real-backend output:\n" + output).isEqualTo(0);
    }
}
