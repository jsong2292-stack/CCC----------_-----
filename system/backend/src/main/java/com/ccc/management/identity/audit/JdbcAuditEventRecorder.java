package com.ccc.management.identity.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
@Profile("mysql")
public class JdbcAuditEventRecorder implements AuditEventRecorder {

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public JdbcAuditEventRecorder(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public void record(AuditEvent event) {
        jdbcClient.sql("""
                        INSERT INTO audit_event (
                            event_id, occurred_at, actor_employee_no, action_code,
                            target_type, target_id, result_code, details_json
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        """)
                .params(
                        event.eventId(),
                        utcDateTime(event.occurredAt()),
                        event.actorEmployeeNo(),
                        event.action(),
                        event.targetType(),
                        event.targetId(),
                        event.result(),
                        serializeDetails(event))
                .update();
    }

    private String serializeDetails(AuditEvent event) {
        try {
            return objectMapper.writeValueAsString(event.details());
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize audit event details", exception);
        }
    }

    private static LocalDateTime utcDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
