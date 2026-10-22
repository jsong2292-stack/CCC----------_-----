package com.ccc.management.identity.audit;

import java.time.Instant;
import java.util.Map;

public record AuditEvent(
        String eventId,
        Instant occurredAt,
        String actorEmployeeNo,
        String action,
        String targetType,
        String targetId,
        String result,
        Map<String, String> details) {

    public AuditEvent {
        details = details == null ? Map.of() : Map.copyOf(details);
    }
}
