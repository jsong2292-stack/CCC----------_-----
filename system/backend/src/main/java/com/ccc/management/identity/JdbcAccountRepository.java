package com.ccc.management.identity;

import java.sql.ResultSet;
import java.sql.SQLException;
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
public class JdbcAccountRepository implements AccountRepository {

    private final JdbcClient jdbcClient;

    public JdbcAccountRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Optional<Account> findByEmployeeNo(String employeeNo) {
        if (employeeNo == null || employeeNo.isBlank()) {
            return Optional.empty();
        }
        return jdbcClient.sql("""
                        SELECT id, employee_no, display_name, department_id, enabled
                        FROM app_user
                        WHERE employee_no = ?
                        """)
                .param(employeeNo.trim())
                .query((rs, rowNum) -> toUserRow(rs))
                .optional()
                .map(user -> new Account(
                        user.employeeNo(),
                        user.displayName(),
                        user.departmentId(),
                        user.enabled(),
                        loadGrants(user.id())));
    }

    @Override
    public void addGrant(String employeeNo, AuthorizationGrant grant) {
        if (employeeNo == null || employeeNo.isBlank()) {
            throw new IllegalArgumentException("Employee number is required");
        }
        Instant now = Instant.now();
        Long userId = jdbcClient.sql("""
                        SELECT id
                        FROM app_user
                        WHERE employee_no = ? AND enabled = TRUE
                        FOR UPDATE
                        """)
                .param(employeeNo.trim())
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("Active account does not exist"));

        jdbcClient.sql("""
                        INSERT INTO authorization_grant (
                            grant_id, user_id, role_code, purpose,
                            approved_by_employee_no, valid_from, valid_to, created_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        """)
                .params(
                        grant.id(),
                        userId,
                        grant.role().name(),
                        grant.purpose(),
                        grant.approvedBy(),
                        utcDateTime(grant.validFrom()),
                        utcDateTime(grant.validTo()),
                        utcDateTime(now))
                .update();

        for (DataScope scope : grant.scopes()) {
            jdbcClient.sql("""
                            INSERT INTO authorization_grant_scope (
                                grant_id, scope_type, scope_value
                            )
                            VALUES (?, ?, ?)
                            """)
                    .params(
                            grant.id(),
                            scope.type().name(),
                            scope.value() == null ? "" : scope.value())
                    .update();
        }
        for (PermissionAction action : grant.deniedActions()) {
            jdbcClient.sql("""
                            INSERT INTO authorization_grant_denied_action (
                                grant_id, action_code
                            )
                            VALUES (?, ?)
                            """)
                    .params(grant.id(), action.name())
                    .update();
        }

        jdbcClient.sql("""
                        UPDATE app_user
                        SET authz_version = authz_version + 1, updated_at = ?
                        WHERE id = ?
                        """)
                .params(utcDateTime(now), userId)
                .update();
    }

    @Override
    public boolean revokeGrant(
            String employeeNo,
            String grantId,
            Instant revokedAt,
            String revokedBy) {
        if (employeeNo == null || employeeNo.isBlank()) {
            return false;
        }
        Long userId = jdbcClient.sql("""
                        SELECT id
                        FROM app_user
                        WHERE employee_no = ?
                        FOR UPDATE
                        """)
                .param(employeeNo.trim())
                .query(Long.class)
                .optional()
                .orElse(null);
        if (userId == null) {
            return false;
        }

        int revoked = jdbcClient.sql("""
                        UPDATE authorization_grant
                        SET revoked_at = ?, revoked_by_employee_no = ?
                        WHERE grant_id = ?
                          AND user_id = ?
                          AND revoked_at IS NULL
                        """)
                .params(
                        utcDateTime(revokedAt),
                        revokedBy,
                        grantId,
                        userId)
                .update();
        if (revoked == 0) {
            return false;
        }

        jdbcClient.sql("""
                        UPDATE app_user
                        SET authz_version = authz_version + 1, updated_at = ?
                        WHERE id = ?
                        """)
                .params(utcDateTime(revokedAt), userId)
                .update();
        return true;
    }

    @Override
    public AccountStatusUpdate updateEnabledStatus(
            String employeeNo,
            boolean enabled,
            Instant updatedAt) {
        if (employeeNo == null || employeeNo.isBlank()) {
            return AccountStatusUpdate.notFound();
        }
        UserRow current = jdbcClient.sql("""
                        SELECT id, employee_no, display_name, department_id, enabled
                        FROM app_user
                        WHERE employee_no = ?
                        FOR UPDATE
                        """)
                .param(employeeNo.trim())
                .query((rs, rowNum) -> toUserRow(rs))
                .optional()
                .orElse(null);
        if (current == null) {
            return AccountStatusUpdate.notFound();
        }
        AccountStatus currentStatus = new AccountStatus(
                current.employeeNo(),
                current.displayName(),
                current.departmentId(),
                current.enabled());
        if (current.enabled() == enabled) {
            return AccountStatusUpdate.unchanged(currentStatus);
        }

        jdbcClient.sql("""
                        UPDATE app_user
                        SET enabled = ?,
                            authz_version = authz_version + 1,
                            updated_at = ?
                        WHERE id = ?
                        """)
                .params(enabled, utcDateTime(updatedAt), current.id())
                .update();
        return AccountStatusUpdate.updated(new AccountStatus(
                current.employeeNo(),
                current.displayName(),
                current.departmentId(),
                enabled));
    }

    private List<AuthorizationGrant> loadGrants(long userId) {
        List<GrantRow> grants = jdbcClient.sql("""
                        SELECT grant_id, role_code, purpose, approved_by_employee_no,
                               valid_from, valid_to, revoked_at,
                               revoked_by_employee_no
                        FROM authorization_grant
                        WHERE user_id = ?
                        ORDER BY created_at, grant_id
                        """)
                .param(userId)
                .query((rs, rowNum) -> toGrantRow(rs))
                .list();
        return grants.stream().map(this::toGrant).toList();
    }

    private AuthorizationGrant toGrant(GrantRow row) {
        return new AuthorizationGrant(
                row.grantId(),
                Role.valueOf(row.roleCode()),
                loadScopes(row.grantId()),
                loadDeniedActions(row.grantId()),
                row.validFrom(),
                row.validTo(),
                row.purpose(),
                row.approvedByEmployeeNo(),
                row.revokedAt(),
                row.revokedByEmployeeNo());
    }

    private List<DataScope> loadScopes(String grantId) {
        return jdbcClient.sql("""
                        SELECT scope_type, scope_value
                        FROM authorization_grant_scope
                        WHERE grant_id = ?
                        ORDER BY scope_type, scope_value
                        """)
                .param(grantId)
                .query((rs, rowNum) -> new DataScope(
                        DataScopeType.valueOf(rs.getString("scope_type")),
                        normalizedScopeValue(rs.getString("scope_value"))))
                .list();
    }

    private List<PermissionAction> loadDeniedActions(String grantId) {
        return jdbcClient.sql("""
                        SELECT action_code
                        FROM authorization_grant_denied_action
                        WHERE grant_id = ?
                        ORDER BY action_code
                        """)
                .param(grantId)
                .query((rs, rowNum) -> PermissionAction.valueOf(rs.getString("action_code")))
                .list();
    }

    private static String normalizedScopeValue(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static UserRow toUserRow(ResultSet rs) throws SQLException {
        return new UserRow(
                rs.getLong("id"),
                rs.getString("employee_no"),
                rs.getString("display_name"),
                rs.getString("department_id"),
                rs.getBoolean("enabled"));
    }

    private static GrantRow toGrantRow(ResultSet rs) throws SQLException {
        return new GrantRow(
                rs.getString("grant_id"),
                rs.getString("role_code"),
                rs.getString("purpose"),
                rs.getString("approved_by_employee_no"),
                rs.getObject("valid_from", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                rs.getObject("valid_to", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                nullableInstant(rs.getObject("revoked_at", LocalDateTime.class)),
                rs.getString("revoked_by_employee_no"));
    }

    private static LocalDateTime utcDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant nullableInstant(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.toInstant(ZoneOffset.UTC);
    }

    private record UserRow(
            long id,
            String employeeNo,
            String displayName,
            String departmentId,
            boolean enabled) {
    }

    private record GrantRow(
            String grantId,
            String roleCode,
            String purpose,
            String approvedByEmployeeNo,
            Instant validFrom,
            Instant validTo,
            Instant revokedAt,
            String revokedByEmployeeNo) {
    }
}
