package com.ccc.management.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "mysql"})
class JdbcAuthorizationPersistenceTest {

    private static final String ADMIN = "TEST-DB-ADMIN-001";
    private static final String CANDIDATE = "TEST-DB-CANDIDATE-001";
    private static final String SECOND_CANDIDATE = "TEST-DB-CANDIDATE-002";
    private static final Instant VALID_FROM = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant VALID_TO = Instant.parse("2099-12-31T23:59:59Z");
    private static final LocalDateTime DATABASE_NOW =
            LocalDateTime.ofInstant(Instant.parse("2026-10-22T00:00:00Z"), ZoneOffset.UTC);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @BeforeEach
    void resetDatabase() {
        jdbcClient.sql("DELETE FROM audit_event").update();
        jdbcClient.sql("DELETE FROM business_editor_appointment").update();
        jdbcClient.sql("DELETE FROM authorization_grant_denied_action").update();
        jdbcClient.sql("DELETE FROM authorization_grant_scope").update();
        jdbcClient.sql("DELETE FROM authorization_grant").update();
        jdbcClient.sql("DELETE FROM app_user").update();

        insertUser(ADMIN, "Test Database Administrator", "DEPT-TEST-IT", true);
        insertUser(CANDIDATE, "Test Database Candidate", "DEPT-TEST-01", true);
        insertUser(SECOND_CANDIDATE, "Test Database Candidate Two", "DEPT-TEST-01", true);
        insertGrant(
                ADMIN,
                "GRANT-DB-ADMIN-ALL",
                Role.SYSTEM_ADMIN,
                DataScopeType.ALL,
                null);
    }

    @Test
    void readsPersistedAuthorizationAndEnforcesItsDataScope() throws Exception {
        insertGrant(
                CANDIDATE,
                "GRANT-DB-EDITOR-A",
                Role.BUSINESS_EDITOR,
                DataScopeType.PRODUCT_CATEGORY,
                "PRODUCT-CATEGORY-A");

        mockMvc.perform(get("/api/v1/me")
                        .header("X-Test-Employee-No", CANDIDATE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeNo").value(CANDIDATE))
                .andExpect(jsonPath("$.displayName").value("Test Database Candidate"))
                .andExpect(jsonPath("$.roles[0]").value("BUSINESS_EDITOR"));

        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", CANDIDATE)
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));

        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", CANDIDATE)
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-B"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORIZATION_DENIED"));
    }

    @Test
    void administratorAddsABusinessEditorAndPersistsGrantAppointmentAndAudit()
            throws Exception {
        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(appointmentRequest(
                                CANDIDATE,
                                "ALL",
                                "null",
                                "APPROVAL-DB-SUCCESS-001")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(appointmentRequest(
                                CANDIDATE,
                                "PRODUCT_CATEGORY",
                                "\"PRODUCT-CATEGORY-A\"",
                                "APPROVAL-DB-SUCCESS-001")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.employeeNo").value(CANDIDATE))
                .andExpect(jsonPath("$.role").value("BUSINESS_EDITOR"))
                .andExpect(jsonPath("$.scope.type").value("PRODUCT_CATEGORY"))
                .andExpect(jsonPath("$.scope.value").value("PRODUCT-CATEGORY-A"));

        long candidateId = accountId(CANDIDATE);
        assertThat(count("""
                SELECT COUNT(*)
                FROM authorization_grant
                WHERE user_id = ? AND role_code = 'BUSINESS_EDITOR'
                """, candidateId)).isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*)
                FROM authorization_grant_scope scope
                JOIN authorization_grant grant_record
                  ON grant_record.grant_id = scope.grant_id
                WHERE grant_record.user_id = ?
                  AND scope.scope_type = 'PRODUCT_CATEGORY'
                  AND scope.scope_value = 'PRODUCT-CATEGORY-A'
                """, candidateId)).isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*)
                FROM business_editor_appointment
                WHERE grantee_user_id = ?
                  AND approval_reference = 'APPROVAL-DB-SUCCESS-001'
                """, candidateId)).isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE actor_employee_no = ?
                  AND action_code = 'BUSINESS_EDITOR_ADD'
                  AND result_code = 'SUCCESS'
                """, ADMIN)).isEqualTo(1);

        mockMvc.perform(get("/api/v1/me")
                        .header("X-Test-Employee-No", CANDIDATE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("BUSINESS_EDITOR"));

        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", CANDIDATE)
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));
    }

    @Test
    void rejectedAppointmentKeepsAuditWithoutCreatingAuthorization() throws Exception {
        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(appointmentRequest(
                                CANDIDATE,
                                "ALL",
                                "null",
                                "APPROVAL-DB-REJECTED-001")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AUTHORIZATION_REQUEST"));

        assertThat(count("""
                SELECT COUNT(*)
                FROM authorization_grant
                WHERE user_id = ? AND role_code = 'BUSINESS_EDITOR'
                """, accountId(CANDIDATE))).isZero();
        assertThat(count("""
                SELECT COUNT(*)
                FROM business_editor_appointment
                WHERE grantee_user_id = ?
                """, accountId(CANDIDATE))).isZero();
        assertThat(count("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE actor_employee_no = ?
                  AND action_code = 'BUSINESS_EDITOR_ADD'
                  AND result_code = 'REJECTED'
                  AND details_json LIKE '%INVALID_SCOPE%'
                """, ADMIN)).isEqualTo(1);
    }

    @Test
    void databaseFailureRollsBackGrantAppointmentAuditAndAuthorizationVersion()
            throws Exception {
        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(appointmentRequest(
                                CANDIDATE,
                                "PRODUCT_CATEGORY",
                                "\"PRODUCT-CATEGORY-A\"",
                                "APPROVAL-DB-DUPLICATE-001")))
                .andExpect(status().isCreated());

        try {
            mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                    .with(csrf())
                    .header("X-Test-Employee-No", ADMIN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(appointmentRequest(
                            SECOND_CANDIDATE,
                            "PRODUCT_CATEGORY",
                            "\"PRODUCT-CATEGORY-A\"",
                            "APPROVAL-DB-DUPLICATE-001")));
        } catch (Exception expectedDatabaseConstraintFailure) {
            // MockMvc rethrows an unhandled persistence exception from the request.
        }

        long secondCandidateId = accountId(SECOND_CANDIDATE);
        assertThat(count("""
                SELECT COUNT(*)
                FROM authorization_grant
                WHERE user_id = ? AND role_code = 'BUSINESS_EDITOR'
                """, secondCandidateId)).isZero();
        assertThat(count("""
                SELECT COUNT(*)
                FROM business_editor_appointment
                WHERE grantee_user_id = ?
                """, secondCandidateId)).isZero();
        assertThat(count("""
                SELECT authz_version
                FROM app_user
                WHERE id = ?
                """, secondCandidateId)).isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE actor_employee_no = ?
                  AND result_code = 'SUCCESS'
                """, ADMIN)).isEqualTo(1);
    }

    @Test
    void administratorRevocationPersistsLifecycleMetadataAndAudit() throws Exception {
        String appointmentId = createBusinessEditorAppointment(
                CANDIDATE,
                "APPROVAL-DB-REVOKE-001");

        mockMvc.perform(post(
                                "/api/v1/admin/business-editor-appointments/{appointmentId}/revoke",
                                appointmentId)
                        .with(csrf())
                        .header("X-Test-Employee-No", ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reason": "Database revocation test",
                                  "revocationReference": "REVOCATION-DB-001"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appointmentId").value(appointmentId))
                .andExpect(jsonPath("$.revokedAt").isNotEmpty())
                .andExpect(jsonPath("$.revokedBy").value(ADMIN))
                .andExpect(jsonPath("$.revocationReason")
                        .value("Database revocation test"))
                .andExpect(jsonPath("$.revocationReference").value("REVOCATION-DB-001"));

        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", CANDIDATE)
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORIZATION_DENIED"));

        assertThat(count("""
                SELECT COUNT(*)
                FROM authorization_grant grant_record
                JOIN business_editor_appointment appointment
                  ON appointment.appointment_id = grant_record.grant_id
                WHERE grant_record.grant_id = ?
                  AND grant_record.revoked_at IS NOT NULL
                  AND grant_record.revoked_by_employee_no = ?
                  AND appointment.revocation_reason = 'Database revocation test'
                  AND appointment.revocation_reference = 'REVOCATION-DB-001'
                """, appointmentId, ADMIN)).isEqualTo(1);
        assertThat(count("""
                SELECT authz_version
                FROM app_user
                WHERE employee_no = ?
                """, CANDIDATE)).isEqualTo(3);
        assertThat(count("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE actor_employee_no = ?
                  AND action_code = 'BUSINESS_EDITOR_REVOKE'
                  AND result_code = 'SUCCESS'
                """, ADMIN)).isEqualTo(1);
    }

    @Test
    void auditFailureRollsBackAuthorizationRevocationAndAppointmentMetadata()
            throws Exception {
        String appointmentId = createBusinessEditorAppointment(
                CANDIDATE,
                "APPROVAL-DB-ROLLBACK-001");

        jdbcClient.sql("""
                        ALTER TABLE audit_event
                        ADD CONSTRAINT ck_test_revocation_audit_failure
                        CHECK (details_json NOT LIKE '%REVOCATION-DB-ROLLBACK-001%')
                        """)
                .update();
        try {
            try {
                mockMvc.perform(post(
                                        "/api/v1/admin/business-editor-appointments/{appointmentId}/revoke",
                                        appointmentId)
                                .with(csrf())
                                .header("X-Test-Employee-No", ADMIN)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "reason": "Rollback verification",
                                          "revocationReference": "REVOCATION-DB-ROLLBACK-001"
                                        }
                                        """));
            } catch (Exception expectedDatabaseConstraintFailure) {
                // MockMvc rethrows the unhandled persistence exception.
            }
        } finally {
            jdbcClient.sql("""
                            ALTER TABLE audit_event
                            DROP CONSTRAINT ck_test_revocation_audit_failure
                            """)
                    .update();
        }

        assertThat(count("""
                SELECT COUNT(*)
                FROM authorization_grant
                WHERE grant_id = ? AND revoked_at IS NULL
                """, appointmentId)).isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*)
                FROM business_editor_appointment
                WHERE appointment_id = ?
                  AND revocation_reason IS NULL
                  AND revocation_reference IS NULL
                """, appointmentId)).isEqualTo(1);
        assertThat(count("""
                SELECT authz_version
                FROM app_user
                WHERE employee_no = ?
                """, CANDIDATE)).isEqualTo(2);
        assertThat(count("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE action_code = 'BUSINESS_EDITOR_REVOKE'
                  AND result_code = 'SUCCESS'
                """)).isZero();
    }

    @Test
    void administratorDisablesAndRestoresPersistedAccountWithExistingAuthorization()
            throws Exception {
        insertGrant(
                CANDIDATE,
                "GRANT-DB-STATUS-EDITOR",
                Role.BUSINESS_EDITOR,
                DataScopeType.PRODUCT_CATEGORY,
                "PRODUCT-CATEGORY-A");

        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", CANDIDATE)
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));

        mockMvc.perform(patch("/api/v1/admin/accounts/{employeeNo}/status", CANDIDATE)
                        .with(csrf())
                        .header("X-Test-Employee-No", ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusChangeRequest(
                                false,
                                "Database account disable test",
                                "STATUS-CHANGE-DB-DISABLE-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        assertThat(count("""
                SELECT COUNT(*)
                FROM app_user
                WHERE employee_no = ? AND enabled = FALSE
                """, CANDIDATE)).isEqualTo(1);
        assertThat(count("""
                SELECT authz_version
                FROM app_user
                WHERE employee_no = ?
                """, CANDIDATE)).isEqualTo(2);
        assertThat(count("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE actor_employee_no = ?
                  AND action_code = 'ACCOUNT_MANAGE'
                  AND target_id = ?
                  AND result_code = 'SUCCESS'
                  AND details_json LIKE '%STATUS-CHANGE-DB-DISABLE-001%'
                """, ADMIN, CANDIDATE)).isEqualTo(1);

        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", CANDIDATE)
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(patch("/api/v1/admin/accounts/{employeeNo}/status", CANDIDATE)
                        .with(csrf())
                        .header("X-Test-Employee-No", ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusChangeRequest(
                                true,
                                "Database account restore test",
                                "STATUS-CHANGE-DB-ENABLE-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        assertThat(count("""
                SELECT authz_version
                FROM app_user
                WHERE employee_no = ?
                """, CANDIDATE)).isEqualTo(3);
        assertThat(count("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE actor_employee_no = ?
                  AND action_code = 'ACCOUNT_MANAGE'
                  AND target_id = ?
                  AND result_code = 'SUCCESS'
                """, ADMIN, CANDIDATE)).isEqualTo(2);

        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", CANDIDATE)
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));
    }

    @Test
    void auditFailureRollsBackPersistedAccountStatusAndAuthorizationVersion()
            throws Exception {
        jdbcClient.sql("""
                        ALTER TABLE audit_event
                        ADD CONSTRAINT ck_test_account_status_audit_failure
                        CHECK (details_json NOT LIKE '%STATUS-CHANGE-DB-ROLLBACK-001%')
                        """)
                .update();
        try {
            try {
                mockMvc.perform(patch(
                                        "/api/v1/admin/accounts/{employeeNo}/status",
                                        CANDIDATE)
                                .with(csrf())
                                .header("X-Test-Employee-No", ADMIN)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(statusChangeRequest(
                                        false,
                                        "Database account rollback test",
                                        "STATUS-CHANGE-DB-ROLLBACK-001")));
            } catch (Exception expectedDatabaseConstraintFailure) {
                // MockMvc rethrows the unhandled persistence exception from the request.
            }
        } finally {
            jdbcClient.sql("""
                            ALTER TABLE audit_event
                            DROP CONSTRAINT ck_test_account_status_audit_failure
                            """)
                    .update();
        }

        assertThat(count("""
                SELECT COUNT(*)
                FROM app_user
                WHERE employee_no = ? AND enabled = TRUE
                """, CANDIDATE)).isEqualTo(1);
        assertThat(count("""
                SELECT authz_version
                FROM app_user
                WHERE employee_no = ?
                """, CANDIDATE)).isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE action_code = 'ACCOUNT_MANAGE'
                  AND result_code = 'SUCCESS'
                """)).isZero();
    }

    private String createBusinessEditorAppointment(
            String employeeNo,
            String approvalReference) throws Exception {
        String response = mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(appointmentRequest(
                                employeeNo,
                                "PRODUCT_CATEGORY",
                                "\"PRODUCT-CATEGORY-A\"",
                                approvalReference)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.appointmentId");
    }

    private void insertUser(
            String employeeNo,
            String displayName,
            String departmentId,
            boolean enabled) {
        jdbcClient.sql("""
                        INSERT INTO app_user (
                            employee_no, display_name, department_id, enabled,
                            authz_version, created_at, updated_at
                        )
                        VALUES (?, ?, ?, ?, 1, ?, ?)
                        """)
                .params(
                        employeeNo,
                        displayName,
                        departmentId,
                        enabled,
                        DATABASE_NOW,
                        DATABASE_NOW)
                .update();
    }

    private void insertGrant(
            String employeeNo,
            String grantId,
            Role role,
            DataScopeType scopeType,
            String scopeValue) {
        jdbcClient.sql("""
                        INSERT INTO authorization_grant (
                            grant_id, user_id, role_code, purpose,
                            approved_by_employee_no, valid_from, valid_to, created_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        """)
                .params(
                        grantId,
                        accountId(employeeNo),
                        role.name(),
                        "Automated database persistence test",
                        ADMIN,
                        LocalDateTime.ofInstant(VALID_FROM, ZoneOffset.UTC),
                        LocalDateTime.ofInstant(VALID_TO, ZoneOffset.UTC),
                        DATABASE_NOW)
                .update();
        jdbcClient.sql("""
                        INSERT INTO authorization_grant_scope (
                            grant_id, scope_type, scope_value
                        )
                        VALUES (?, ?, ?)
                        """)
                .params(
                        grantId,
                        scopeType.name(),
                        scopeValue == null ? "" : scopeValue)
                .update();
    }

    private long accountId(String employeeNo) {
        return jdbcClient.sql("""
                        SELECT id
                        FROM app_user
                        WHERE employee_no = ?
                        """)
                .param(employeeNo)
                .query(Long.class)
                .single();
    }

    private long count(String sql, Object parameter) {
        return jdbcClient.sql(sql)
                .param(parameter)
                .query(Long.class)
                .single();
    }

    private long count(String sql, Object... parameters) {
        return jdbcClient.sql(sql)
                .params(parameters)
                .query(Long.class)
                .single();
    }

    private long count(String sql) {
        return jdbcClient.sql(sql)
                .query(Long.class)
                .single();
    }

    private static String appointmentRequest(
            String employeeNo,
            String scopeType,
            String scopeValueJson,
            String approvalReference) {
        return """
                {
                  "employeeNo": "%s",
                  "scopeType": "%s",
                  "scopeValue": %s,
                  "purpose": "Automated database persistence test",
                  "validFrom": "2026-01-01T00:00:00Z",
                  "validTo": "2099-12-31T23:59:59Z",
                  "approvalReference": "%s"
                }
                """.formatted(employeeNo, scopeType, scopeValueJson, approvalReference);
    }

    private static String statusChangeRequest(
            boolean enabled,
            String reason,
            String changeReference) {
        return """
                {
                  "enabled": %s,
                  "reason": "%s",
                  "changeReference": "%s"
                }
                """.formatted(enabled, reason, changeReference);
    }
}
