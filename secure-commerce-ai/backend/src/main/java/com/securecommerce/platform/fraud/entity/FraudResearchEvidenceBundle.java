package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_research_evidence_bundles", indexes = {
        @Index(name = "idx_res_bundle_ds", columnList = "dataset_version, created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudResearchEvidenceBundle {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "bundle_id", nullable = false, unique = true, length = 64)
    private String bundleId;

    @Column(name = "dataset_version", nullable = false, length = 64)
    private String datasetVersion;

    @Column(name = "bundle_checksum", nullable = false, length = 128)
    private String bundleChecksum;

    @Column(name = "completeness_status", nullable = false, length = 40)
    @Builder.Default
    private String completenessStatus = "INCOMPLETE_EVIDENCE";

    @Column(name = "bundle_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String bundleJson = "{}";

    @Column(name = "missing_evidence_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String missingEvidenceJson = "[]";

    @Column(name = "created_by", nullable = false, length = 120)
    private String createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
