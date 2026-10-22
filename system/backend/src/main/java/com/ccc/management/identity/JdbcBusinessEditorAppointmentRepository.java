package com.ccc.management.identity;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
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

    @Override
    public List<BusinessEditorAppointment> findAll() {
        return jdbcClient.sql("""
                        SELECT appointment.appointment_id, account.employee_no,
                               appointment.role_code, appointment.scope_type,
                               appointment.scope_value, appointment.purpose,
                               appointment.valid_from, appointment.valid_to,
                               appointment.approval_reference,
                               appointment.approved_by_employee_no,
                               appointment.approved_at,
                               grant_record.revoked_at,
                               grant_record.revoked_by_employee_no,
                               appointment.revocation_reason,
                               appointment.revocation_reference
                        FROM business_editor_appointment appointment
                        JOIN app_user account
                          ON account.id = appointment.grantee_user_id
                        JOIN authorization_grant grant_record
                          ON grant_record.grant_id = appointment.appointment_id
                        ORDER BY appointment.approved_at DESC, appointment.appointment_id
                        """)
                .query((rs, rowNum) -> toAppointment(rs))
                .list();
    }

    @Override
    public Optional<BusinessEditorAppointment> findByIdForUpdate(String appointmentId) {
        return jdbcClient.sql("""
                        SELECT appointment.appointment_id, account.employee_no,
                               appointment.role_code, appointment.scope_type,
                               appointment.scope_value, appointment.purpose,
                               appointment.valid_from, appointment.valid_to,
                               appointment.approval_reference,
                               appointment.approved_by_employee_no,
                               appointment.approved_at,
                               grant_record.revoked_at,
                               grant_record.revoked_by_employee_no,
                               appointment.revocation_reason,
                               appointment.revocation_reference
                        FROM business_editor_appointment appointment
                        JOIN app_user account
                          ON account.id = appointment.grantee_user_id
                        JOIN authorization_grant grant_record
                          ON grant_record.grant_id = appointment.appointment_id
                        WHERE appointment.appointment_id = ?
                        FOR UPDATE
                        """)
                .param(appointmentId)
                .query((rs, rowNum) -> toAppointment(rs))
                .optional();
    }

    @Override
    public boolean markRevoked(
            String appointmentId,
            Instant revokedAt,
            String revokedBy,
            String revocationReason,
            String revocationReference) {
        int updated = jdbcClient.sql("""
                        UPDATE business_editor_appointment
                        SET revocation_reason = ?, revocation_reference = ?
                        WHERE appointment_id = ?
                          AND revocation_reference IS NULL
                          AND EXISTS (
                              SELECT 1
                              FROM authorization_grant
                              WHERE grant_id = ?
                                AND revoked_at IS NOT NULL
                                AND revoked_by_employee_no = ?
                          )
                        """)
                .params(
                        revocationReason,
                        revocationReference,
                        appointmentId,
                        appointmentId,
                        revokedBy)
                .update();
        return updated == 1;
    }

    private static LocalDateTime utcDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant utcInstant(LocalDateTime dateTime) {
        return dateTime.toInstant(ZoneOffset.UTC);
    }

    private static Instant nullableInstant(LocalDateTime dateTime) {
        return dateTime == null ? null : utcInstant(dateTime);
    }

    private static String normalizedScopeValue(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static BusinessEditorAppointment toAppointment(java.sql.ResultSet rs)
            throws java.sql.SQLException {
        return new BusinessEditorAppointment(
                rs.getString("appointment_id"),
                rs.getString("employee_no"),
                Role.valueOf(rs.getString("role_code")),
                new DataScope(
                        DataScopeType.valueOf(rs.getString("scope_type")),
                        normalizedScopeValue(rs.getString("scope_value"))),
                rs.getString("purpose"),
                utcInstant(rs.getObject("valid_from", LocalDateTime.class)),
                utcInstant(rs.getObject("valid_to", LocalDateTime.class)),
                rs.getString("approval_reference"),
                rs.getString("approved_by_employee_no"),
                utcInstant(rs.getObject("approved_at", LocalDateTime.class)),
                nullableInstant(rs.getObject("revoked_at", LocalDateTime.class)),
                rs.getString("revoked_by_employee_no"),
                rs.getString("revocation_reason"),
                rs.getString("revocation_reference"));
    }
}
