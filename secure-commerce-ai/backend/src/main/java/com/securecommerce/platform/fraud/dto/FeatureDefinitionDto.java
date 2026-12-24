package com.securecommerce.platform.fraud.dto;

public record FeatureDefinitionDto(
        String name,
        String dataType,
        String description,
        String source,
        String calculationLogic,
        String missingValueHandling,
        boolean availableAtOrderTime
) {}
