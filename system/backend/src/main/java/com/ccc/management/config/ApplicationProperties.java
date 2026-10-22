package com.ccc.management.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app")
public record ApplicationProperties(
        @NotBlank String environment,
        @NotBlank String version,
        @NotNull RuntimeRole runtimeRole,
        @Valid @NotNull Security security) {

    public enum RuntimeRole {
        WEB,
        WORKER
    }

    public record Security(boolean testIdentityEnabled) {
    }
}
