package com.ccc.management.config;

import com.ccc.management.identity.Account;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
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

    public record Security(
            boolean testIdentityEnabled,
            @Valid @NotNull List<Account> testIdentities) {
    }
}
