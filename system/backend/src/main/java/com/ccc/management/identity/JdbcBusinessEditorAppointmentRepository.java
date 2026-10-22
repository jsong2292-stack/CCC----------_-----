package com.ccc.management.identity;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@Profile("mysql")
public class JdbcBusinessEditorAppointmentRepository
        implements BusinessEditorAppointmentRepository {

    private final JdbcClient jdbcClient;

    public JdbcBusinessEditorAppointmentRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void save(BusinessEditorAppointment appointment) {
        long granteeUserId = jdbcClient.sql("""
                        SELECT id
                        FROM app_user
                        WHERE employee_no = ? AND enabled = TRUE
                        """)
                .param(appointment.employeeNo())
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new IllegalStateException(
                        "Business editor account does not exist"));

        jdbcClient.sql("""
                        INSERT INTO business_editor_appointment (
                            appointment_id, grantee_user_id, role_code,
                            scope_type, scope_value, purpose, valid_from, valid_to,
                            approval_reference, approved_by_employee_no, approved_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """)
                .params(
                        appointment.appointmentId(),
                        granteeUserId,
                        appointment.role().name(),
                        appointment.scope().type().name(),
                        appointment.scope().value() == null ? "" : appointment.scope().value(),
                        appointment.purpose(),
                        utcDateTime(appointment.validFrom()),
                        utcDateTime(appointment.validTo()),
                        appointment.approvalReference(),
                        appointment.approvedBy(),
                        utcDateTime(appointment.approvedAt()))
                .update();
    }

    private static LocalDateTime utcDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
