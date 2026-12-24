package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudCanaryConfiguration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface FraudCanaryConfigurationRepository extends JpaRepository<FraudCanaryConfiguration, Long> {
    Optional<FraudCanaryConfiguration> findByConfigKey(String configKey);
}
