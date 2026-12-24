package com.securecommerce.platform;

import com.securecommerce.platform.fraud.repository.FraudBackupValidationRecordRepository;
import com.securecommerce.platform.fraud.service.OperationalResilienceService;
import com.securecommerce.platform.security.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint23InfrastructureAndBackupValidationIntegrationTest {

    private static final String SHA_A = "a".repeat(64);
    private static final String SHA_B = "b".repeat(64);

    @Autowired private MockMvc mockMvc;
    @Autowired private OperationalResilienceService operationalResilienceService;
    @Autowired private FraudBackupValidationRecordRepository backupRepository;

    @Test
    void unauthenticatedAndNonAdminRejectedFromBackupMetadataValidation() throws Exception {
        mockMvc.perform(post("/admin/fraud/operations/backup-validation/verify-metadata")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "s23_customer@shopivo.test", roles = "CUSTOMER")
    void customerForbiddenFromBackupMetadataValidation() throws Exception {
        mockMvc.perform(post("/admin/fraud/operations/backup-validation/verify-metadata")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "s23_admin@shopivo.test", roles = "ADMIN")
    void backupMetadataValidationVerifiesChecksumsAndBlocksLiveDatabaseTargets() throws Exception {
        // 1. Valid matching checksum -> INTEGRITY_VERIFIED, restoreTestStatus remains NOT_TESTED
        mockMvc.perform(post("/admin/fraud/operations/backup-validation/verify-metadata")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "backupSource": "POSTGRES_DUMP",
                                  "backupLabel": "Nightly isolated dump check",
                                  "backupSizeBytes": 1048576,
                                  "registeredChecksum": "%s",
                                  "observedChecksum": "%s"
                                }
                                """.formatted(SHA_A, SHA_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.validationStatus").value("INTEGRITY_VERIFIED"))
                .andExpect(jsonPath("$.data.checksumVerified").value(true))
                .andExpect(jsonPath("$.data.restoreTestStatus").value("NOT_TESTED"));

        // 2. Checksum mismatch -> FAILED
        mockMvc.perform(post("/admin/fraud/operations/backup-validation/verify-metadata")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "backupSource": "POSTGRES_DUMP",
                                  "backupSizeBytes": 2048,
                                  "registeredChecksum": "%s",
                                  "observedChecksum": "%s"
                                }
                                """.formatted(SHA_A, SHA_B)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.validationStatus").value("FAILED"))
                .andExpect(jsonPath("$.data.checksumVerified").value(false));

        // 3. Targeting live/production database name -> 400 Bad Request
        mockMvc.perform(post("/admin/fraud/operations/backup-validation/verify-metadata")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "backupSource": "POSTGRES_DUMP",
                                  "backupSizeBytes": 2048,
                                  "registeredChecksum": "%s",
                                  "targetRestoreDatabase": "securecommerce"
                                }
                                """.formatted(SHA_A)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Live/production database names are strictly prohibited for restore verification."));
    }

    @Test
    void jwtUtilRejectsPlaceholderAndWeakSecretsInProductionProfile() {
        MockEnvironment prodEnv = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        prodEnv.setActiveProfiles("prod");

        assertThatThrownBy(() -> new JwtUtil(JwtUtil.DEFAULT_DEV_SECRET, 86400000L, prodEnv))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("default development JWT secret placeholder");

        assertThatThrownBy(() -> new JwtUtil("short-secret", 86400000L, prodEnv))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 256 bits");

        JwtUtil validProd = new JwtUtil("A_Valid_Externalized_256_Bit_Production_JWT_Secret_Value_123456", 86400000L, prodEnv);
        assertThat(validProd.generateToken(1L, "ADMIN")).isNotBlank();
    }
}
