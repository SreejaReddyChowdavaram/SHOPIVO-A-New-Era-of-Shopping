package com.securecommerce.platform.fraud.dto;

public record RiskFactor(
        String code,
        int points,
        String title,
        String description,
        String severity,
        double weight,
        String evidence
) {
    public RiskFactor {
        if (severity == null) severity = "MEDIUM";
        if (evidence == null) evidence = description;
    }

    public RiskFactor(String code, int points, String title, String description, String severity) {
        this(code, points, title, description, severity, 1.0, description);
    }
}
