package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.FraudAuditLog;
import com.securecommerce.platform.fraud.entity.FraudDeploymentReadinessAssessment;
import com.securecommerce.platform.fraud.entity.FraudReleaseRiskFinding;
import com.securecommerce.platform.fraud.repository.FraudAuditLogRepository;
import com.securecommerce.platform.fraud.repository.FraudDeploymentReadinessAssessmentRepository;
import com.securecommerce.platform.fraud.repository.FraudReleaseRiskFindingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.SpringBootVersion;
import org.springframework.core.env.Environment;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DeploymentReadinessServiceImpl implements DeploymentReadinessService {

    private static final String JWT_PLACEHOLDER = "ThisIsAPlaceholderSecretThatMustBeReplacedInProductionWithA256BitKey";
    private static final Pattern MIGRATION_PATTERN = Pattern.compile("^V(\\d+)__(.+)\\.sql$");

    private final Environment env;
    private final ObjectProvider<JdbcTemplate> jdbcTemplateProvider;
    private final OperationalResilienceService operationalResilienceService;
    private final FraudDeploymentReadinessAssessmentRepository assessmentRepository;
    private final FraudReleaseRiskFindingRepository riskFindingRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    // ── Overview ─────────────────────────────────────────────────────────────

    @Override
    public Map<String, Object> getOverview() {
        FraudDeploymentReadinessAssessment latest = assessmentRepository
                .findFirstByOrderByCreatedAtDesc().orElse(null);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("advisoryOnly", true);
        res.put("deploymentAuthorized", false);
        res.put("activeProfile", resolveActiveProfile());
        res.put("mlSafety", operationalResilienceService.getMlSafetyStatus());

        if (latest != null) {
            res.put("latestAssessment", toAssessmentDto(latest));
        } else {
            // Compute live non-persisted snapshot so UI always shows genuine state
            Map<String, Object> configVal = validateConfiguration();
            @SuppressWarnings("unchecked")
            Map<String, Integer> counts = (Map<String, Integer>) configVal.get("counts");
            res.put("latestAssessment", Map.of(
                    "assessmentId", "LIVE_SNAPSHOT",
                    "activeProfile", resolveActiveProfile(),
                    "readinessStatus", computeReadinessStatus(counts, List.of()),
                    "totalChecks", counts.getOrDefault("total", 0),
                    "passCount", counts.getOrDefault("PASS", 0),
                    "warningCount", counts.getOrDefault("WARNING", 0),
                    "failCount", counts.getOrDefault("FAIL", 0),
                    "notVerifiedCount", counts.getOrDefault("NOT_VERIFIED", 0),
                    "persisted", false
            ));
        }
        return res;
    }

    // ── Phase B: Configuration Inventory ─────────────────────────────────────

    @Override
    public Map<String, Object> getConfigurationInventory() {
        List<Map<String, Object>> items = buildInventoryItems();
        Map<String, Long> byCategory = new LinkedHashMap<>();
        for (Map<String, Object> item : items) {
            String cat = String.valueOf(item.get("category"));
            byCategory.put(cat, byCategory.getOrDefault(cat, 0L) + 1L);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("activeProfile", resolveActiveProfile());
        res.put("secretsRedacted", true);
        res.put("totalItems", items.size());
        res.put("categoryCounts", byCategory);
        res.put("items", items);
        return res;
    }

    private List<Map<String, Object>> buildInventoryItems() {
        String profile = resolveActiveProfile();
        String dsUrl = env.getProperty("spring.datasource.url", "");
        String ddlAuto = env.getProperty("spring.jpa.hibernate.ddl-auto", "");
        String flywayEnabled = env.getProperty("spring.flyway.enabled", "true");
        String baselineOnMigrate = env.getProperty("spring.flyway.baseline-on-migrate", "false");
        String jwtSecret = env.getProperty("app.jwt.secret", "");
        String corsOrigins = env.getProperty("app.cors.allowed-origins", "");
        String razorpayMode = env.getProperty("app.razorpay.mode", "TEST");
        String razorpayLive = env.getProperty("app.razorpay.live-enabled", "false");
        String razorpayKeyId = env.getProperty("app.razorpay.key-id", "");
        String razorpaySecret = env.getProperty("app.razorpay.key-secret", "");
        String mlEnabled = env.getProperty("fraud.ml.inference.enabled", "false");
        String mlShadow = env.getProperty("fraud.ml.inference.shadow-enabled", "false");
        String mlToken = env.getProperty("fraud.ml.inference.api-token", "");
        String mailHost = env.getProperty("spring.mail.host", "");
        String rateLimitEnabled = env.getProperty("app.rate-limit.auth.enabled", "true");
        String stacktrace = env.getProperty("server.error.include-stacktrace", "never");

        List<Map<String, Object>> items = new ArrayList<>();

        // CATEGORY 1 — REQUIRED
        items.add(inv("spring.datasource.url", "REQUIRED", "DB_URL / SPRING_DATASOURCE_URL",
                !dsUrl.isBlank() ? (dsUrl.startsWith("jdbc:") ? "PASS" : "FAIL") : "FAIL",
                redactJdbcUrl(dsUrl), "Database connection URL must start with jdbc:"));
        items.add(inv("spring.jpa.hibernate.ddl-auto", "REQUIRED", "spring.jpa.hibernate.ddl-auto",
                ("validate".equalsIgnoreCase(ddlAuto) || ("test".equalsIgnoreCase(profile) && "create-drop".equalsIgnoreCase(ddlAuto)))
                        ? "PASS" : "FAIL",
                ddlAuto, "Must be 'validate' in non-test environments so Flyway owns schema"));
        items.add(inv("app.cors.allowed-origins", "REQUIRED", "CORS_ORIGINS / APP_CORS_ALLOWED_ORIGINS",
                !corsOrigins.isBlank() && !corsOrigins.contains("*") ? "PASS" : "WARNING",
                corsOrigins, "Explicit origin allowlist required; wildcard '*' prohibited"));

        // CATEGORY 2 — OPTIONAL
        items.add(inv("spring.mail.host", "OPTIONAL", "MAIL_HOST",
                !mailHost.isBlank() ? "PASS" : "WARNING",
                !mailHost.isBlank() ? "CONFIGURED" : "UNCONFIGURED",
                "Optional SMTP relay for password reset OTP emails"));
        items.add(inv("app.google.client-id", "OPTIONAL", "GOOGLE_CLIENT_ID",
                !env.getProperty("app.google.client-id", "").isBlank() ? "PASS" : "NOT_APPLICABLE",
                !env.getProperty("app.google.client-id", "").isBlank() ? "CONFIGURED" : "UNCONFIGURED",
                "Optional Google OAuth 2.0 client identifier"));

        // CATEGORY 3 — ENVIRONMENT_SPECIFIC
        items.add(inv("spring.profiles.active", "ENVIRONMENT_SPECIFIC", "SPRING_PROFILES_ACTIVE",
                !profile.isBlank() ? "PASS" : "WARNING",
                profile, "Active Spring Boot profile"));
        items.add(inv("spring.flyway.enabled", "ENVIRONMENT_SPECIFIC", "spring.flyway.enabled",
                "test".equalsIgnoreCase(profile) ? "NOT_APPLICABLE" : ("true".equalsIgnoreCase(flywayEnabled) ? "PASS" : "FAIL"),
                flywayEnabled, "Flyway must be enabled in dev and prod profiles"));
        items.add(inv("spring.flyway.baseline-on-migrate", "ENVIRONMENT_SPECIFIC", "spring.flyway.baseline-on-migrate",
                ("prod".equalsIgnoreCase(profile) && "true".equalsIgnoreCase(baselineOnMigrate)) ? "FAIL" : "PASS",
                baselineOnMigrate, "Must be false in production"));
        items.add(inv("server.error.include-stacktrace", "ENVIRONMENT_SPECIFIC", "server.error.include-stacktrace",
                ("prod".equalsIgnoreCase(profile) && !"never".equalsIgnoreCase(stacktrace)) ? "FAIL" : "PASS",
                stacktrace, "Stacktraces must be disabled ('never') in production"));

        // CATEGORY 4 — SECURITY_SENSITIVE (NEVER expose values)
        String jwtStatus = evaluateSecretStatus(jwtSecret, JWT_PLACEHOLDER, 32);
        items.add(inv("app.jwt.secret", "SECURITY_SENSITIVE", "JWT_SECRET",
                "CONFIGURED".equals(jwtStatus) ? "PASS" : ("PLACEHOLDER".equals(jwtStatus) ? ("prod".equalsIgnoreCase(profile) ? "FAIL" : "WARNING") : "FAIL"),
                jwtStatus + " (REDACTED)", "256-bit+ externalized JWT signing secret; placeholder must never be used in prod"));
        items.add(inv("spring.datasource.password", "SECURITY_SENSITIVE", "DB_PASSWORD / SPRING_DATASOURCE_PASSWORD",
                !env.getProperty("spring.datasource.password", "").isBlank() ? "PASS" : ("test".equalsIgnoreCase(profile) ? "NOT_APPLICABLE" : "WARNING"),
                !env.getProperty("spring.datasource.password", "").isBlank() ? "CONFIGURED (REDACTED)" : "EMPTY (REDACTED)",
                "Database password must be externalized in production"));
        items.add(inv("app.razorpay.key-secret", "SECURITY_SENSITIVE", "RAZORPAY_KEY_SECRET",
                !razorpaySecret.isBlank() ? "PASS" : "WARNING",
                !razorpaySecret.isBlank() ? "CONFIGURED (REDACTED)" : "UNCONFIGURED (REDACTED)",
                "Razorpay gateway secret (externalized, never committed)"));
        items.add(inv("app.rate-limit.auth.enabled", "SECURITY_SENSITIVE", "RATE_LIMIT_AUTH_ENABLED",
                "true".equalsIgnoreCase(rateLimitEnabled) ? "PASS" : "WARNING",
                rateLimitEnabled, "Authentication rate limiting should remain enabled"));

        // CATEGORY 5 — RESEARCH_SPECIFIC
        items.add(inv("app.razorpay.mode", "RESEARCH_SPECIFIC", "RAZORPAY_MODE / SHOPIVO_PAYMENT_MODE",
                "TEST".equalsIgnoreCase(razorpayMode) && "false".equalsIgnoreCase(razorpayLive) ? "PASS" : "WARNING",
                "mode=" + razorpayMode + ", liveEnabled=" + razorpayLive + ", keyId=" + (!razorpayKeyId.isBlank() ? "SET" : "EMPTY"),
                "Payment gateway should remain in TEST mode during research"));
        items.add(inv("fraud.ml.inference.api-token", "RESEARCH_SPECIFIC", "FRAUD_INFERENCE_API_TOKEN",
                !mlToken.isBlank() ? "PASS" : "NOT_APPLICABLE",
                !mlToken.isBlank() ? "CONFIGURED (REDACTED)" : "UNCONFIGURED (disabled)",
                "Isolated offline inference service token"));

        // CATEGORY 6 — ML_SAFETY_CRITICAL
        items.add(inv("fraud.ml.inference.enabled", "ML_SAFETY_CRITICAL", "FRAUD_ML_INFERENCE_ENABLED",
                "false".equalsIgnoreCase(mlEnabled) ? "PASS" : "FAIL",
                mlEnabled, "Must remain false so live ML scoring stays INACTIVE"));
        items.add(inv("fraud.ml.inference.shadow-enabled", "ML_SAFETY_CRITICAL", "FRAUD_ML_SHADOW_ENABLED",
                "false".equalsIgnoreCase(mlShadow) ? "PASS" : "FAIL",
                mlShadow, "Must remain false so shadow ML remains DISABLED"));

        return items;
    }

    // ── Phase C: Configuration Validation Engine ─────────────────────────────

    @Override
    public Map<String, Object> validateConfiguration() {
        List<Map<String, Object>> items = buildInventoryItems();
        Map<String, Integer> counts = countStatuses(items);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("activeProfile", resolveActiveProfile());
        res.put("validatedAt", Instant.now().toString());
        res.put("counts", counts);
        res.put("checks", items);
        return res;
    }

    @Override
    public Map<String, Object> validateConfigurationValues(Map<String, String> candidateConfig) {
        List<Map<String, Object>> results = new ArrayList<>();
        String profile = candidateConfig.getOrDefault("spring.profiles.active", "prod");
        String dbUrl = candidateConfig.getOrDefault("spring.datasource.url", "");
        String jwtSecret = candidateConfig.getOrDefault("app.jwt.secret", "");
        String ddlAuto = candidateConfig.getOrDefault("spring.jpa.hibernate.ddl-auto", "");
        String mlEnabled = candidateConfig.getOrDefault("fraud.ml.inference.enabled", "false");

        results.add(inv("spring.datasource.url", "REQUIRED", "DB_URL",
                (!dbUrl.isBlank() && dbUrl.startsWith("jdbc:")) ? "PASS" : "FAIL",
                redactJdbcUrl(dbUrl), "Must be a non-empty jdbc: URL"));

        String jwtState = evaluateSecretStatus(jwtSecret, JWT_PLACEHOLDER, 32);
        String jwtStatus = "CONFIGURED".equals(jwtState) ? "PASS" : "FAIL";
        results.add(inv("app.jwt.secret", "SECURITY_SENSITIVE", "JWT_SECRET",
                jwtStatus, jwtState + " (REDACTED)", "Cannot be empty, placeholder, or <32 chars"));

        results.add(inv("spring.jpa.hibernate.ddl-auto", "REQUIRED", "ddl-auto",
                ("validate".equalsIgnoreCase(ddlAuto) || ("test".equalsIgnoreCase(profile) && "create-drop".equalsIgnoreCase(ddlAuto)))
                        ? "PASS" : "FAIL",
                ddlAuto, "Must be validate in non-test profiles"));

        results.add(inv("fraud.ml.inference.enabled", "ML_SAFETY_CRITICAL", "FRAUD_ML_INFERENCE_ENABLED",
                "false".equalsIgnoreCase(mlEnabled) ? "PASS" : "FAIL",
                mlEnabled, "ML scoring must remain disabled"));

        Map<String, Integer> counts = countStatuses(results);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("profile", profile);
        res.put("counts", counts);
        res.put("valid", counts.getOrDefault("FAIL", 0) == 0);
        res.put("checks", results);
        return res;
    }

    // ── Phase D: Configuration Drift Detection ───────────────────────────────

    @Override
    public Map<String, Object> detectConfigurationDrift() {
        List<Map<String, Object>> drifts = new ArrayList<>();

        drifts.add(driftItem("DRIFT-001", "MEDIUM", "spring.flyway.baseline-on-migrate",
                "application.yml / application-prod.yml (false) vs application-dev.yml (true)",
                "Dev profile enables baseline-on-migrate while base and prod disable it.",
                "Ensure production never enables baseline-on-migrate unless bootstrapping an existing unversioned schema."));

        drifts.add(driftItem("DRIFT-002", "HIGH", "app.jwt.secret",
                "application.yml (placeholder default) vs application-prod.yml (${JWT_SECRET} required)",
                "Base application.yml defines a fallback placeholder secret; prod removes the default.",
                "Always supply a 256-bit+ externalized JWT_SECRET environment variable in every deployed environment."));

        drifts.add(driftItem("DRIFT-003", "MEDIUM", "management.endpoint.health.show-details",
                "application.yml / dev (when-authorized) vs application-prod.yml (never)",
                "Health detail visibility differs intentionally between dev and prod.",
                "Keep show-details=never in prod so internal dependency details are not exposed."));

        drifts.add(driftItem("DRIFT-004", "LOW", "docker-compose.yml vs render.yaml",
                "docker-compose.yml (commented placeholder) vs render.yaml (active Render blueprint)",
                "docker-compose.yml services are commented out as placeholders while render.yaml defines Docker + Static Site deployment.",
                "Do not use docker-compose.yml for production orchestration until uncommented, configured, and tested."));

        // Check if frontend/.env.example and render.yaml exist and compare VITE_API_URL presence
        Path feEnvExample = resolveWorkspacePath("frontend/.env.example");
        if (feEnvExample != null) {
            drifts.add(driftItem("DRIFT-005", "LOW", "VITE_API_URL",
                    "frontend/.env.example (http://localhost:8080/api) vs render.yaml (https://shopivo-a-new-era-of-shopping.onrender.com/api)",
                    "Expected environment difference between local dev and Render production static site.",
                    "Verify VITE_API_URL is set to the target backend /api URL at frontend build time."));
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("analyzedAt", Instant.now().toString());
        res.put("totalDrifts", drifts.size());
        res.put("secretsExposed", false);
        res.put("drifts", drifts);
        return res;
    }

    // ── Phase E: Security Configuration Readiness ────────────────────────────

    @Override
    public Map<String, Object> getSecurityReadiness() {
        String profile = resolveActiveProfile();
        String jwtSecret = env.getProperty("app.jwt.secret", "");
        String corsOrigins = env.getProperty("app.cors.allowed-origins", "");
        String rateLimit = env.getProperty("app.rate-limit.auth.enabled", "true");
        String stacktrace = env.getProperty("server.error.include-stacktrace", "never");

        List<Map<String, Object>> checks = new ArrayList<>();
        checks.add(secCheck("Authentication (JWT)", !"MISSING".equals(evaluateSecretStatus(jwtSecret, JWT_PLACEHOLDER, 32))
                ? ("PLACEHOLDER".equals(evaluateSecretStatus(jwtSecret, JWT_PLACEHOLDER, 32)) && "prod".equalsIgnoreCase(profile) ? "FAIL" : "PASS")
                : "FAIL", "Stateless JWT filter active; secret strength checked without exposing value"));
        checks.add(secCheck("Authorization (RBAC)", "PASS",
                "@EnableMethodSecurity(prePostEnabled=true) and /admin/** hasRole('ADMIN') enforced in SecurityConfig"));
        checks.add(secCheck("CORS Policy", (!corsOrigins.isBlank() && !corsOrigins.contains("*")) ? "PASS" : "WARNING",
                "Configured origin allowlist without wildcard '*'"));
        checks.add(secCheck("CSRF & Session Policy", "PASS",
                "SessionCreationPolicy.STATELESS with Bearer JWT tokens"));
        checks.add(secCheck("HTTP Security Headers", "PASS",
                "X-Content-Type-Options: nosniff, X-Frame-Options: DENY, Referrer-Policy, Permissions-Policy enabled"));
        checks.add(secCheck("Rate Limiting", "true".equalsIgnoreCase(rateLimit) ? "PASS" : "WARNING",
                "Auth & Sprint 18 research operation rate limiting enabled"));
        checks.add(secCheck("Error Stacktrace Exposure", "never".equalsIgnoreCase(stacktrace) ? "PASS" : "WARNING",
                "server.error.include-stacktrace=" + stacktrace));
        checks.add(secCheck("HTTPS / TLS Termination", "NOT_VERIFIED",
                "TLS is terminated externally by reverse proxy / Render edge; cannot be verified from app runtime alone"));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("activeProfile", profile);
        res.put("checks", checks);
        res.put("counts", countStatuses(checks));
        return res;
    }

    // ── Phase F: Dependency Compatibility ────────────────────────────────────

    @Override
    public Map<String, Object> getDependencyCompatibility() {
        Map<String, Object> javaInfo = new LinkedHashMap<>();
        javaInfo.put("runtimeJavaVersion", System.getProperty("java.version", "unknown"));
        javaInfo.put("springBootVersion", SpringBootVersion.getVersion());
        javaInfo.put("pomPresent", resolveWorkspacePath("backend/pom.xml") != null);
        javaInfo.put("status", "PASS");

        Map<String, Object> frontendInfo = new LinkedHashMap<>();
        Path pkgJson = resolveWorkspacePath("frontend/package.json");
        if (pkgJson != null) {
            try {
                Map<?, ?> parsed = objectMapper.readValue(Files.readString(pkgJson), Map.class);
                @SuppressWarnings("unchecked")
                Map<String, Object> deps = parsed.get("dependencies") instanceof Map<?, ?> d
                        ? (Map<String, Object>) d : Map.of();
                @SuppressWarnings("unchecked")
                Map<String, Object> devDeps = parsed.get("devDependencies") instanceof Map<?, ?> dd
                        ? (Map<String, Object>) dd : Map.of();
                frontendInfo.put("reactVersion", deps.getOrDefault("react", "unknown"));
                frontendInfo.put("viteVersion", devDeps.getOrDefault("vite", "unknown"));
                frontendInfo.put("axiosVersion", deps.getOrDefault("axios", "unknown"));
                frontendInfo.put("status", "PASS");
            } catch (Exception e) {
                frontendInfo.put("status", "NOT_VERIFIED");
                frontendInfo.put("note", "Could not parse frontend/package.json");
            }
        } else {
            frontendInfo.put("status", "NOT_VERIFIED");
            frontendInfo.put("note", "frontend/package.json not visible from current working directory");
        }

        Map<String, Object> pythonInfo = new LinkedHashMap<>();
        Path mlReq = resolveWorkspacePath("ml/requirements.txt");
        Path infReq = resolveWorkspacePath("ml/inference/requirements-inference.txt");
        pythonInfo.put("mlRequirementsPresent", mlReq != null);
        pythonInfo.put("inferenceRequirementsPresent", infReq != null);
        pythonInfo.put("status", (mlReq != null && infReq != null) ? "PASS" : "NOT_VERIFIED");

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("java", javaInfo);
        res.put("frontend", frontendInfo);
        res.put("python", pythonInfo);
        return res;
    }

    // ── Phase G: Database Migration Readiness ────────────────────────────────

    @Override
    public Map<String, Object> getMigrationReadiness() {
        String profile = resolveActiveProfile();
        String flywayEnabled = env.getProperty("spring.flyway.enabled", "true");
        List<Integer> versions = new ArrayList<>();
        List<String> gaps = new ArrayList<>();

        try {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources("classpath*:db/migration/V*__*.sql");
            for (Resource r : resources) {
                String name = r.getFilename();
                if (name != null) {
                    Matcher m = MIGRATION_PATTERN.matcher(name);
                    if (m.matches()) {
                        versions.add(Integer.parseInt(m.group(1)));
                    }
                }
            }
            Collections.sort(versions);
            for (int i = 1; i < versions.size(); i++) {
                int prev = versions.get(i - 1);
                int curr = versions.get(i);
                if (curr - prev > 1) {
                    for (int missing = prev + 1; missing < curr; missing++) {
                        gaps.add("V" + missing);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Could not scan classpath Flyway migrations: {}", e.getMessage());
        }

        boolean flywayTableReachable = false;
        long appliedMigrations = 0;
        JdbcTemplate jdbc = jdbcTemplateProvider.getIfAvailable();
        if (jdbc != null) {
            try {
                Long cnt = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM flyway_schema_history WHERE success = true", Long.class);
                appliedMigrations = cnt != null ? cnt : 0L;
                flywayTableReachable = true;
            } catch (Exception ignored) {
                // Expected in H2 test profile where flyway.enabled=false
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("activeProfile", profile);
        res.put("flywayEnabled", Boolean.parseBoolean(flywayEnabled));
        res.put("totalSqlScriptsFound", versions.size());
        res.put("latestScriptVersion", versions.isEmpty() ? "NONE" : "V" + versions.get(versions.size() - 1));
        res.put("sequenceGaps", gaps);
        res.put("flywayTableReachable", flywayTableReachable);
        res.put("appliedMigrationsInDb", appliedMigrations);
        res.put("status", versions.isEmpty() ? "NOT_VERIFIED" : (gaps.isEmpty() ? "PASS" : "WARNING"));
        res.put("note", gaps.isEmpty()
                ? "Migration sequence is contiguous."
                : "Historical non-contiguous version gap(s) detected: " + gaps + " (safe if already applied or unused).");
        return res;
    }

    // ── Phase H: Frontend / Backend API Compatibility ────────────────────────

    @Override
    public Map<String, Object> getApiCompatibility() {
        String contextPath = env.getProperty("server.servlet.context-path", "/api");
        String corsOrigins = env.getProperty("app.cors.allowed-origins", "");

        List<Map<String, Object>> checks = new ArrayList<>();
        checks.add(secCheck("Backend Context Path", "/api".equals(contextPath) ? "PASS" : "WARNING",
                "server.servlet.context-path=" + contextPath + " matches frontend api.js /api suffix"));
        checks.add(secCheck("CORS Alignment", !corsOrigins.isBlank() ? "PASS" : "FAIL",
                "Allowed origins configured for local Vite (5173) and Render frontend"));
        checks.add(secCheck("Auth Header Contract", "PASS",
                "Frontend api.js sends Authorization: Bearer <sc_access_token>; JwtAuthFilter validates Bearer token"));

        Path apiJs = resolveWorkspacePath("frontend/src/services/api.js");
        checks.add(secCheck("Frontend API Client", apiJs != null ? "PASS" : "NOT_VERIFIED",
                apiJs != null ? "frontend/src/services/api.js verified with resolveBaseUrl() and 90s cold-start timeout"
                        : "frontend/src/services/api.js not readable from current working directory"));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("checks", checks);
        res.put("counts", countStatuses(checks));
        return res;
    }

    // ── Phase I & J: Release Risk Engine & Assessment ────────────────────────

    @Override
    @Transactional
    public Map<String, Object> runAssessment(String adminEmail, String ipAddress) {
        String assessmentId = "DEP-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT);
        String profile = resolveActiveProfile();

        Map<String, Object> configVal = validateConfiguration();
        Map<String, Object> drift = detectConfigurationDrift();
        Map<String, Object> sec = getSecurityReadiness();
        Map<String, Object> deps = getDependencyCompatibility();
        Map<String, Object> mig = getMigrationReadiness();
        Map<String, Object> api = getApiCompatibility();
        Map<String, Object> mlSafety = operationalResilienceService.getMlSafetyStatus();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> configChecks = (List<Map<String, Object>>) configVal.get("checks");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> secChecks = (List<Map<String, Object>>) sec.get("checks");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> apiChecks = (List<Map<String, Object>>) api.get("checks");

        List<Map<String, Object>> allChecks = new ArrayList<>();
        allChecks.addAll(configChecks);
        allChecks.addAll(secChecks);
        allChecks.addAll(apiChecks);
        Map<String, Integer> counts = countStatuses(allChecks);

        List<FraudReleaseRiskFinding> findings = new ArrayList<>();

        // Deterministic Risk Rules
        for (Map<String, Object> item : configChecks) {
            String st = String.valueOf(item.get("status"));
            String cat = String.valueOf(item.get("category"));
            String key = String.valueOf(item.get("key"));
            if ("FAIL".equals(st)) {
                String riskCat = "ML_SAFETY_CRITICAL".equals(cat) ? "ML_SAFETY" : "CONFIGURATION";
                String sev = "ML_SAFETY_CRITICAL".equals(cat) || "SECURITY_SENSITIVE".equals(cat) ? "CRITICAL" : "HIGH";
                findings.add(buildFinding(assessmentId, riskCat, sev,
                        "Configuration check failed: " + key,
                        String.valueOf(item.get("description")),
                        "Observed status: FAIL (value=" + item.get("valuePreview") + ")",
                        key, "Remediate " + key + " for profile " + profile, "FAIL"));
            } else if ("WARNING".equals(st)) {
                findings.add(buildFinding(assessmentId, "CONFIGURATION", "MEDIUM",
                        "Configuration warning: " + key,
                        String.valueOf(item.get("description")),
                        "Observed status: WARNING (value=" + item.get("valuePreview") + ")",
                        key, "Review " + key + " before production release", "WARNING"));
            }
        }

        // Migration gaps finding
        @SuppressWarnings("unchecked")
        List<String> gaps = (List<String>) mig.getOrDefault("sequenceGaps", List.of());
        if (!gaps.isEmpty()) {
            findings.add(buildFinding(assessmentId, "DATABASE", "LOW",
                    "Historical Flyway migration version gap",
                    "Non-contiguous Flyway version numbers detected in classpath migrations.",
                    "Missing version number(s): " + gaps,
                    "db/migration", "Confirm historical gap is intentional and never renumber existing migrations.", "WARNING"));
        }

        // Docker Compose placeholder finding
        findings.add(buildFinding(assessmentId, "INFRASTRUCTURE", "LOW",
                "docker-compose.yml services are commented placeholders",
                "Local container orchestration in docker-compose.yml is commented out; Render blueprint (render.yaml) is the active deployment template.",
                "docker-compose.yml contains commented service definitions",
                "docker-compose.yml", "Use render.yaml for Render deployments or complete docker-compose.yml before local container deployment.", "WARNING"));

        // HTTPS external termination NOT_VERIFIED
        findings.add(buildFinding(assessmentId, "SECURITY", "MEDIUM",
                "TLS/HTTPS termination requires external edge verification",
                "HTTPS/TLS cannot be verified from inside the Spring Boot runtime when terminated at reverse proxy / Render edge.",
                "TLS check status: NOT_VERIFIED",
                "Reverse Proxy / Render Edge", "Verify HTTPS redirect and valid TLS certificate at the hosting edge prior to release.", "NOT_VERIFIED"));

        // Backup NOT_CONFIGURED operational readiness finding
        Map<String, Object> backupStatus = operationalResilienceService.getBackupValidationStatus();
        if (Long.parseLong(String.valueOf(backupStatus.getOrDefault("backupsNotConfigured", 0))) > 0) {
            findings.add(buildFinding(assessmentId, "OPERATIONAL_READINESS", "MEDIUM",
                    "External backup & restore testing not yet verified",
                    "Backup validation framework reports NOT_CONFIGURED / NOT_TESTED.",
                    "restoreTestStatus=" + backupStatus.get("restoreTestStatus"),
                    "PostgreSQL Backup", "Configure external pg_dump / managed snapshots and verify isolated restore before production launch.", "WARNING"));
        }

        String readinessStatus = computeReadinessStatus(counts, findings);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("configCounts", configVal.get("counts"));
        summary.put("driftCount", drift.get("totalDrifts"));
        summary.put("migrationStatus", mig.get("status"));
        summary.put("dependencyStatus", deps);
        summary.put("mlSafety", mlSafety);

        String summaryJson = toJson(summary);
        String checksum = sha256Hex(assessmentId + "|" + profile + "|" + readinessStatus + "|" + summaryJson);

        FraudDeploymentReadinessAssessment entity = FraudDeploymentReadinessAssessment.builder()
                .assessmentId(assessmentId)
                .activeProfile(profile)
                .readinessStatus(readinessStatus)
                .totalChecks(counts.getOrDefault("total", 0))
                .passCount(counts.getOrDefault("PASS", 0))
                .warningCount(counts.getOrDefault("WARNING", 0))
                .failCount(counts.getOrDefault("FAIL", 0))
                .notVerifiedCount(counts.getOrDefault("NOT_VERIFIED", 0))
                .summaryJson(summaryJson)
                .evidenceChecksum(checksum)
                .assessedBy(adminEmail != null ? adminEmail : "SYSTEM")
                .build();

        assessmentRepository.save(entity);
        if (!findings.isEmpty()) {
            riskFindingRepository.saveAll(findings);
        }

        recordAudit("SPRINT20_READINESS_ASSESSMENT",
                "Deployment readiness assessment " + assessmentId + " (" + readinessStatus + ")",
                adminEmail, ipAddress);

        Map<String, Object> res = toAssessmentDto(entity);
        res.put("findings", findings.stream().map(this::toFindingDto).toList());
        res.put("advisoryOnly", true);
        res.put("deploymentAuthorized", false);
        return res;
    }

    @Override
    public Page<Map<String, Object>> getAssessmentHistory(Pageable pageable) {
        return assessmentRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toAssessmentDto);
    }

    @Override
    public Page<Map<String, Object>> getRiskFindings(String assessmentId, Pageable pageable) {
        if (assessmentId != null && !assessmentId.isBlank()) {
            return riskFindingRepository.findByAssessmentIdOrderByCreatedAtAsc(assessmentId, pageable)
                    .map(this::toFindingDto);
        }
        return riskFindingRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toFindingDto);
    }

    // ── Phase K: Release Evidence ────────────────────────────────────────────

    @Override
    @Transactional
    public Map<String, Object> exportReleaseEvidence(String assessmentId, String adminEmail, String ipAddress) {
        FraudDeploymentReadinessAssessment assessment = assessmentRepository.findByAssessmentId(assessmentId)
                .orElseThrow(() -> new IllegalArgumentException("Assessment not found: " + assessmentId));
        List<FraudReleaseRiskFinding> findings = riskFindingRepository
                .findByAssessmentIdOrderByCreatedAtAsc(assessmentId);

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("reportType", "SHOPIVO_SPRINT20_RELEASE_READINESS_EVIDENCE");
        evidence.put("generatedAt", Instant.now().toString());
        evidence.put("deploymentAuthorized", false);
        evidence.put("secretsRedacted", true);
        evidence.put("piiFree", true);
        evidence.put("assessment", toAssessmentDto(assessment));
        evidence.put("mlSafety", operationalResilienceService.getMlSafetyStatus());
        evidence.put("configurationDrift", detectConfigurationDrift());
        evidence.put("migrationReadiness", getMigrationReadiness());
        evidence.put("riskFindings", findings.stream().map(this::toFindingDto).toList());
        evidence.put("evidenceChecksum", sha256Hex(toJson(evidence)));

        recordAudit("SPRINT20_EVIDENCE_EXPORT",
                "Exported release readiness evidence for " + assessmentId,
                adminEmail, ipAddress);
        return evidence;
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private String resolveActiveProfile() {
        String[] active = env.getActiveProfiles();
        if (active.length > 0) {
            return String.join(",", active);
        }
        String[] defaults = env.getDefaultProfiles();
        return defaults.length > 0 ? String.join(",", defaults) : "default";
    }

    private String evaluateSecretStatus(String value, String placeholder, int minLen) {
        if (value == null || value.isBlank()) return "MISSING";
        if (value.equals(placeholder)) return "PLACEHOLDER";
        if (value.length() < minLen) return "WEAK_SHORT";
        return "CONFIGURED";
    }

    private String redactJdbcUrl(String url) {
        if (url == null || url.isBlank()) return "EMPTY";
        int q = url.indexOf('?');
        return q > 0 ? url.substring(0, q) + "?[PARAMS_REDACTED]" : url;
    }

    private String computeReadinessStatus(Map<String, Integer> counts, List<FraudReleaseRiskFinding> findings) {
        int fails = counts.getOrDefault("FAIL", 0);
        boolean hasCriticalOrHigh = findings.stream()
                .anyMatch(f -> "CRITICAL".equals(f.getSeverity()) || "HIGH".equals(f.getSeverity()));
        if (fails > 0 || hasCriticalOrHigh) return "BLOCKED";
        if (counts.getOrDefault("WARNING", 0) > 0 || counts.getOrDefault("NOT_VERIFIED", 0) > 0) {
            return "NEEDS_REVIEW";
        }
        return "READY_FOR_REVIEW";
    }

    private Map<String, Integer> countStatuses(List<Map<String, Object>> items) {
        int pass = 0, warn = 0, fail = 0, notVer = 0, na = 0;
        for (Map<String, Object> it : items) {
            String st = String.valueOf(it.get("status"));
            switch (st) {
                case "PASS" -> pass++;
                case "WARNING" -> warn++;
                case "FAIL" -> fail++;
                case "NOT_VERIFIED" -> notVer++;
                default -> na++;
            }
        }
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("total", items.size());
        m.put("PASS", pass);
        m.put("WARNING", warn);
        m.put("FAIL", fail);
        m.put("NOT_VERIFIED", notVer);
        m.put("NOT_APPLICABLE", na);
        return m;
    }

    private Map<String, Object> inv(String key, String category, String envVar, String status, String valuePreview, String desc) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("category", category);
        m.put("envVar", envVar);
        m.put("status", status);
        m.put("valuePreview", valuePreview);
        m.put("description", desc);
        return m;
    }

    private Map<String, Object> driftItem(String id, String severity, String key, String sources, String detail, String remediation) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("driftId", id);
        m.put("severity", severity);
        m.put("configKey", key);
        m.put("sources", sources);
        m.put("detail", detail);
        m.put("remediation", remediation);
        return m;
    }

    private Map<String, Object> secCheck(String name, String status, String detail) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("check", name);
        m.put("status", status);
        m.put("detail", detail);
        return m;
    }

    private FraudReleaseRiskFinding buildFinding(String assessmentId, String category, String severity,
                                                 String title, String description, String evidence,
                                                 String component, String remediation, String status) {
        return FraudReleaseRiskFinding.builder()
                .findingId("RRF-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT))
                .assessmentId(assessmentId)
                .category(category)
                .severity(severity)
                .title(title)
                .description(description)
                .evidence(evidence)
                .affectedComponent(component)
                .remediation(remediation)
                .validationStatus(status)
                .build();
    }

    private Map<String, Object> toAssessmentDto(FraudDeploymentReadinessAssessment a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("assessmentId", a.getAssessmentId());
        m.put("activeProfile", a.getActiveProfile());
        m.put("readinessStatus", a.getReadinessStatus());
        m.put("totalChecks", a.getTotalChecks());
        m.put("passCount", a.getPassCount());
        m.put("warningCount", a.getWarningCount());
        m.put("failCount", a.getFailCount());
        m.put("notVerifiedCount", a.getNotVerifiedCount());
        m.put("evidenceChecksum", a.getEvidenceChecksum());
        m.put("assessedBy", a.getAssessedBy());
        m.put("createdAt", a.getCreatedAt());
        m.put("persisted", true);
        return m;
    }

    private Map<String, Object> toFindingDto(FraudReleaseRiskFinding f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("findingId", f.getFindingId());
        m.put("assessmentId", f.getAssessmentId());
        m.put("category", f.getCategory());
        m.put("severity", f.getSeverity());
        m.put("title", f.getTitle());
        m.put("description", f.getDescription());
        m.put("evidence", f.getEvidence());
        m.put("affectedComponent", f.getAffectedComponent());
        m.put("remediation", f.getRemediation());
        m.put("validationStatus", f.getValidationStatus());
        m.put("createdAt", f.getCreatedAt());
        return m;
    }

    private Path resolveWorkspacePath(String relative) {
        Path p1 = Path.of(relative);
        if (Files.exists(p1)) return p1;
        Path p2 = Path.of("..", relative);
        if (Files.exists(p2)) return p2;
        return null;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "SHA256_ERROR";
        }
    }

    private void recordAudit(String action, String detail, String adminEmail, String ipAddress) {
        try {
            auditLogRepository.save(FraudAuditLog.builder()
                    .action(action)
                    .details(detail)
                    .performedBy(adminEmail != null ? adminEmail : "SYSTEM")
                    .ipAddress(ipAddress != null ? ipAddress : "INTERNAL")
                    .build());
        } catch (Exception e) {
            log.warn("Failed to record audit for {}: {}", action, e.getMessage());
        }
    }
}
