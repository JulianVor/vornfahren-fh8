package de.vornfahren.gov;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "vornfahren.gov")
public record GovProperties(String mode, String baseUrl, Integer cacheTtlDays, Integer timeoutSeconds, String attribution) {

    public int ttlDays() {
        return cacheTtlDays == null ? 30 : cacheTtlDays;
    }

    public int timeout() {
        return timeoutSeconds == null ? 10 : timeoutSeconds;
    }
}
