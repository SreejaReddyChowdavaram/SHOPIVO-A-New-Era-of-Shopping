package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_dataset_access_logs", indexes = {
        @Index(name = "idx_dataset_access_ver", columnList = "dataset_version, accessed_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudDatasetAccessLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "dataset_version", nullable = false, length = 64)
    private String datasetVersion;

    @Column(name = "action_type", nullable = false, length = 40)
    private String actionType;

    @Column(name = "actor_ref", nullable = false, length = 120)
    private String actorRef;

    @Column(name = "ip_address", length = 64)
    private String ipAddress;

    @Column(name = "record_count", nullable = false)
    private int recordCount;

    @Column(name = "export_format", length = 20)
    private String exportFormat;

    @Column(name = "correlation_id", nullable = false, length = 64)
    private String correlationId;

    @CreationTimestamp
    @Column(name = "accessed_at", nullable = false, updatable = false)
    private Instant accessedAt;
}
