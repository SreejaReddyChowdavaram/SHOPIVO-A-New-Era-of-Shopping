package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_artifact_integrity_checks", indexes = {
        @Index(name = "idx_art_integrity_artifact", columnList = "artifact_id, validated_at DESC"),
        @Index(name = "idx_art_integrity_status",   columnList = "validation_status, validated_at DESC"),
        @Index(name = "idx_art_integrity_run",      columnList = "run_id, validated_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudArtifactIntegrityCheck {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "check_id", nullable = false, unique = true, length = 64)
    private String checkId;

    @Column(name = "artifact_id", nullable = false, length = 64)
    private String artifactId;

    @Column(name = "run_id", nullable = false, length = 64)
    private String runId;

    @Column(name = "artifact_type", nullable = false, length = 50)
    private String artifactType;

    @Column(name = "artifact_path", nullable = false, length = 255)
    private String artifactPath;

    @Column(name = "registered_checksum", nullable = false, length = 128)
    private String registeredChecksum;

    @Column(name = "observed_checksum", length = 128)
    private String observedChecksum;

    @Column(name = "registered_size_bytes", nullable = false)
    private long registeredSizeBytes;

    @Column(name = "observed_size_bytes")
    private Long observedSizeBytes;

    @Column(name = "file_exists", nullable = false)
    @Builder.Default
    private boolean fileExists = false;

    @Column(name = "checksum_matches")
    private Boolean checksumMatches;

    @Column(name = "size_matches")
    private Boolean sizeMatches;

    @Column(name = "validation_status", nullable = false, length = 30)
    private String validationStatus; // VALID, MISSING, CHECKSUM_MISMATCH, SIZE_MISMATCH, ERROR

    @Column(name = "recommendation", columnDefinition = "TEXT")
    private String recommendation;

    @Column(name = "validated_by", nullable = false, length = 120)
    @Builder.Default
    private String validatedBy = "SYSTEM";

    @Column(name = "validated_at", nullable = false)
    private Instant validatedAt;
}
