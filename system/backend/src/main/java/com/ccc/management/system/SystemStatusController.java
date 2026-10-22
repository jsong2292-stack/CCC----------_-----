package com.ccc.management.system;

import com.ccc.management.config.ApplicationProperties;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SystemStatusController {

    private final ApplicationProperties properties;

    SystemStatusController(ApplicationProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/api/v1/system/status")
    SystemStatus systemStatus() {
        return new SystemStatus(
                "ccc-management",
                properties.version(),
                properties.environment(),
                properties.runtimeRole().name().toLowerCase(),
                "DEFAULT_DENY",
                Map.of(
                        "identity", "PENDING",
                        "database", "PENDING",
                        "fileStorage", "PENDING",
                        "notification", "PENDING"));
    }

    @GetMapping("/health/live")
    Map<String, String> liveness() {
        return Map.of("status", "UP");
    }

    @GetMapping("/health/ready")
    Map<String, String> readiness() {
        return Map.of("status", "UP");
    }

    @GetMapping("/version")
    Map<String, String> version() {
        return Map.of(
                "service", "ccc-management",
                "version", properties.version(),
                "environment", properties.environment());
    }

    record SystemStatus(
            String service,
            String version,
            String environment,
            String runtimeRole,
            String securityMode,
            Map<String, String> integrations) {
    }
}
