package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudExperimentConfig;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FraudExperimentConfigRepository extends JpaRepository<FraudExperimentConfig, Long> {
    Optional<FraudExperimentConfig> findByConfigId(String configId);
    Page<FraudExperimentConfig> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
