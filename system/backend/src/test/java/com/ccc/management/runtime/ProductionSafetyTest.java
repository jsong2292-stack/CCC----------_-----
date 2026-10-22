package com.ccc.management.runtime;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ccc.management.CccManagementApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

class ProductionSafetyTest {

    @Test
    void refusesToStartProductionWithTestIdentityEnabled() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(CccManagementApplication.class)
                .web(WebApplicationType.NONE)
                .profiles("prod")
                .run(
                        "--spring.main.banner-mode=off",
                        "--app.security.test-identity-enabled=true"))
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("Test identity must be disabled in production");
    }

    @Test
    void refusesToStartProductionWithConfiguredTestIdentities() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(CccManagementApplication.class)
                .web(WebApplicationType.NONE)
                .profiles("prod")
                .run(
                        "--spring.main.banner-mode=off",
                        "--app.security.test-identities[0].employee-no=TEST-IDENTITY",
                        "--app.security.test-identities[0].display-name=Test Identity",
                        "--app.security.test-identities[0].department-id=DEPT-TEST-01"))
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("Test identities must be empty in production");
    }
}
