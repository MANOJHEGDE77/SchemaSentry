package com.schemasentry.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("schemasentry")
public record AppProperties(
        Security security,
        Ai ai,
        Jobs jobs,
        Limits limits,
        Risk risk
) {
    public record Security(
            String jwtSecret,
            long jwtTtlSeconds,
            String credentialsMasterKey,
            boolean secureCookies,
            boolean allowPrivateDbHosts
    ) {}

    public record Ai(
            String baseUrl,
            String serviceToken,
            int connectTimeoutMs,
            int validateTimeoutMs,
            int analyzeTimeoutMs,
            String rulesetVersion
    ) {}

    public record Jobs(
            boolean enabled,
            int maxConcurrentJobs,
            int leaseSeconds,
            int maxAttempts,
            long pollDelayMs
    ) {}

    public record Limits(
            int maxSqlBytes,
            int maxCodeContextBytes,
            int dbConnectTimeoutSeconds,
            int dbQueryTimeoutSeconds
    ) {}

    public record Risk(
            int mediumThreshold,
            int highThreshold,
            int criticalThreshold,
            int requireApprovalScore
    ) {
        public String severityFor(int score) {
            if (score >= criticalThreshold) return "CRITICAL";
            if (score >= highThreshold) return "HIGH";
            if (score >= mediumThreshold) return "MEDIUM";
            return "LOW";
        }
    }
}
