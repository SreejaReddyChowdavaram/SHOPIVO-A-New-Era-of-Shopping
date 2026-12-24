package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudMlMonitoringConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface FraudMlMonitoringConfigRepository extends JpaRepository<FraudMlMonitoringConfig, Long> {
    Optional<FraudMlMonitoringConfig> findByConfigKey(String configKey);
}
