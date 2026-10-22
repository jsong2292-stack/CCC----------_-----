package com.ccc.management.config;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("prod")
class ProductionSafetyValidator {

    private final ApplicationProperties properties;

    ProductionSafetyValidator(ApplicationProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void validate() {
        if (properties.security().testIdentityEnabled()) {
            throw new IllegalStateException("Test identity must be disabled in production");
        }
        if (!properties.security().testIdentities().isEmpty()) {
            throw new IllegalStateException("Test identities must be empty in production");
        }
    }
}
