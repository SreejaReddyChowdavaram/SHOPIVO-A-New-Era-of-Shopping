package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_experiment_configs", indexes = {
        @Index(name = "idx_exp_cfg_dataset", columnList = "dataset_version, created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudExperimentConfig {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "config_id", nullable = false, unique = true, length = 64)
    private String configId;

    @Column(name = "config_version", nullable = false, length = 20)
    @Builder.Default
    private String configVersion = "1.0.0";

    @Column(name = "experiment_name", nullable = false, length = 120)
    private String experimentName;

    @Column(name = "research_objective", nullable = false, length = 255)
    private String researchObjective;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "dataset_version", nullable = false, length = 64)
    private String datasetVersion;

    @Column(name = "feature_groups_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String featureGroupsJson = "[]";

    @Column(name = "algorithm", nullable = false, length = 50)
    private String algorithm;

    @Column(name = "hyperparameters_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String hyperparametersJson = "{}";

    @Column(name = "evaluation_strategy", nullable = false, length = 40)
    @Builder.Default
    private String evaluationStrategy = "GROUP_CHRONOLOGICAL";

    @Column(name = "random_seed", nullable = false)
    @Builder.Default
    private int randomSeed = 42;

    @Column(name = "config_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String configJson = "{}";

    @Column(name = "config_checksum", nullable = false, length = 128)
    private String configChecksum;

    @Column(name = "validation_status", nullable = false, length = 30)
    @Builder.Default
    private String validationStatus = "VALIDATED";

    @Column(name = "created_by", nullable = false, length = 120)
    private String createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
