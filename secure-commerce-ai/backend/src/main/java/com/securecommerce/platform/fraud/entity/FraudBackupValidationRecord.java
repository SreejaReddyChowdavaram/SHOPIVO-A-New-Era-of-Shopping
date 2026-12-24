package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_backup_validation_records", indexes = {
        @Index(name = "idx_backup_val_source", columnList = "backup_source, created_at DESC"),
        @Index(name = "idx_backup_val_status", columnList = "validation_status, created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudBackupValidationRecord {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "validation_id", nullable = false, unique = true, length = 64)
    private String validationId;

    @Column(name = "backup_source", nullable = false, length = 120)
    private String backupSource;

    @Column(name = "backup_label", length = 120)
    private String backupLabel;

    @Column(name = "backup_detected", nullable = false)
    @Builder.Default
    private boolean backupDetected = false;

    @Column(name = "backup_path", length = 512)
    private String backupPath;

    @Column(name = "backup_size_bytes")
    private Long backupSizeBytes;

    @Column(name = "backup_timestamp")
    private Instant backupTimestamp;

    @Column(name = "registered_checksum", length = 128)
    private String registeredChecksum;

    @Column(name = "observed_checksum", length = 128)
    private String observedChecksum;

    @Column(name = "checksum_verified")
    private Boolean checksumVerified;

    @Column(name = "validation_status", nullable = false, length = 40)
    private String validationStatus; // NOT_CONFIGURED, DETECTED, INTEGRITY_VERIFIED, RESTORE_NOT_TESTED, FAILED

    @Column(name = "restore_test_status", nullable = false, length = 40)
    @Builder.Default
    private String restoreTestStatus = "NOT_TESTED";

    @Column(name = "validation_findings", columnDefinition = "TEXT")
    private String validationFindings;

    @Column(name = "limitations_note", columnDefinition = "TEXT")
    private String limitationsNote;

    @Column(name = "validated_by", nullable = false, length = 120)
    @Builder.Default
    private String validatedBy = "SYSTEM";

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "validated_at")
    private Instant validatedAt;
}
