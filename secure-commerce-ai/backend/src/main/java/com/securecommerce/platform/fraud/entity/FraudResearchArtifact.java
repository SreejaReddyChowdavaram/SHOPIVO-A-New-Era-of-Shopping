package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_research_artifacts", indexes = {
        @Index(name = "idx_res_art_run", columnList = "run_id, created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudResearchArtifact {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "artifact_id", nullable = false, unique = true, length = 64)
    private String artifactId;

    @Column(name = "run_id", nullable = false, length = 64)
    private String runId;

    @Column(name = "artifact_type", nullable = false, length = 50)
    private String artifactType;

    @Column(name = "artifact_path", nullable = false, length = 255)
    private String artifactPath;

    @Column(name = "sha256_checksum", nullable = false, length = 128)
    private String sha256Checksum;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "integrity_status", nullable = false, length = 30)
    @Builder.Default
    private String integrityStatus = "VERIFIED";

    @Column(name = "metadata_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String metadataJson = "{}";

    @Column(name = "created_by", nullable = false, length = 120)
    private String createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
