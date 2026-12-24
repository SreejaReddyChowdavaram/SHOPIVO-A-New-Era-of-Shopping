package com.securecommerce.platform.fraud.dto;

import java.time.Instant;
import java.util.List;

public record DatasetMetadataResponse(
        String featureSchemaVersion,
        long totalRecords,
        long labeledRecordsCount,
        long fraudCasesCount,
        long legitimateCasesCount,
        long unlabeledExcludedCount,
        List<String> featureNames,
        Instant generatedAt
) {}
