package com.ccc.management.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ccc.management.identity.audit.InMemoryAuditEventRecorder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccountStatusAccessApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryAuditEventRecorder auditEventRecorder;

    @Test
    void administratorDisablesAccountAndItsNextRequestIsRejectedImmediately()
            throws Exception {
        mockMvc.perform(get("/api/v1/me")
                        .header("X-Test-Employee-No", "TEST-ACCOUNT-STATUS-001"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/admin/accounts/{employeeNo}/status",
                                "TEST-ACCOUNT-STATUS-001")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "enabled": false,
                                  "reason": "Test account deactivation",
                                  "changeReference": "STATUS-CHANGE-TEST-001"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeNo").value("TEST-ACCOUNT-STATUS-001"))
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(get("/api/v1/me")
                        .header("X-Test-Employee-No", "TEST-ACCOUNT-STATUS-001"))
                .andExpect(status().isUnauthorized());

        assertThat(auditEventRecorder.events())
                .anySatisfy(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-ADMIN-001");
                    assertThat(event.action()).isEqualTo("ACCOUNT_MANAGE");
                    assertThat(event.targetType()).isEqualTo("ACCOUNT");
                    assertThat(event.targetId()).isEqualTo("TEST-ACCOUNT-STATUS-001");
                    assertThat(event.result()).isEqualTo("SUCCESS");
                    assertThat(event.details())
                            .containsEntry("enabled", "false")
                            .containsEntry("reason", "Test account deactivation")
                            .containsEntry("changeReference", "STATUS-CHANGE-TEST-001");
                });
    }

    @Test
    void administratorReadsAccountStatusByEmployeeNumber() throws Exception {
        mockMvc.perform(get("/api/v1/admin/accounts/{employeeNo}",
                                "TEST-NO-ROLE-001")
                        .header("X-Test-Employee-No", "TEST-ADMIN-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeNo").value("TEST-NO-ROLE-001"))
                .andExpect(jsonPath("$.displayName").value("Test User Without Role"))
                .andExpect(jsonPath("$.departmentId").value("DEPT-TEST-01"))
                .andExpect(jsonPath("$.enabled").value(true));
    }

    @Test
    void ordinaryBusinessEditorCannotChangeAccountStatus() throws Exception {
        int auditCountBefore = auditEventRecorder.events().size();

        mockMvc.perform(patch("/api/v1/admin/accounts/{employeeNo}/status",
                                "TEST-ACCOUNT-STATUS-UNCHANGED-001")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-EDITOR-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusChangeRequest(
                                false,
                                "Unauthorized status change",
                                "STATUS-CHANGE-DENIED-001")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORIZATION_DENIED"));

        assertThat(auditEventRecorder.events()).hasSize(auditCountBefore + 1);
        assertThat(auditEventRecorder.events().getLast())
                .satisfies(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-EDITOR-001");
                    assertThat(event.action()).isEqualTo("ACCOUNT_MANAGE");
                    assertThat(event.result()).isEqualTo("DENIED");
                });
    }

    @Test
    void administratorCannotDisableTheirOwnAccount() throws Exception {
        mockMvc.perform(patch("/api/v1/admin/accounts/{employeeNo}/status",
                                "TEST-ADMIN-001")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusChangeRequest(
                                false,
                                "Self-disable boundary test",
                                "STATUS-CHANGE-SELF-001")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SELF_DISABLE_FORBIDDEN"));

        assertThat(auditEventRecorder.events().getLast())
                .satisfies(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-ADMIN-001");
                    assertThat(event.action()).isEqualTo("ACCOUNT_MANAGE");
                    assertThat(event.targetId()).isEqualTo("TEST-ADMIN-001");
                    assertThat(event.result()).isEqualTo("REJECTED");
                    assertThat(event.details()).containsEntry(
                            "reason", "SELF_DISABLE_FORBIDDEN");
                });
    }

    @Test
    void unknownAccountCannotBeManaged() throws Exception {
        mockMvc.perform(patch("/api/v1/admin/accounts/{employeeNo}/status",
                                "TEST-ACCOUNT-STATUS-UNKNOWN-001")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusChangeRequest(
                                false,
                                "Unknown account test",
                                "STATUS-CHANGE-UNKNOWN-001")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void repeatedStatusChangeReturnsConflictWithoutDuplicatingSuccessAudit()
            throws Exception {
        mockMvc.perform(patch("/api/v1/admin/accounts/{employeeNo}/status",
                                "TEST-ACCOUNT-STATUS-UNCHANGED-001")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusChangeRequest(
                                true,
                                "Repeated status test",
                                "STATUS-CHANGE-REPEATED-001")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACCOUNT_STATUS_UNCHANGED"));

        assertThat(auditEventRecorder.events().getLast())
                .satisfies(event -> {
                    assertThat(event.action()).isEqualTo("ACCOUNT_MANAGE");
                    assertThat(event.result()).isEqualTo("REJECTED");
                    assertThat(event.details()).containsEntry("reason", "STATUS_UNCHANGED");
                });
    }

    @Test
    void administratorCanEnableADisabledAccount() throws Exception {
        mockMvc.perform(patch("/api/v1/admin/accounts/{employeeNo}/status",
                                "TEST-ACCOUNT-STATUS-DISABLED-001")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusChangeRequest(
                                true,
                                "Restore account access",
                                "STATUS-CHANGE-ENABLE-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeNo")
                        .value("TEST-ACCOUNT-STATUS-DISABLED-001"))
                .andExpect(jsonPath("$.enabled").value(true));

        mockMvc.perform(get("/api/v1/me")
                        .header("X-Test-Employee-No", "TEST-ACCOUNT-STATUS-DISABLED-001"))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"reason\":\"Missing enabled\",\"changeReference\":\"REF-001\"}",
            "{\"enabled\":false,\"reason\":\" \",\"changeReference\":\"REF-001\"}",
            "{\"enabled\":false,\"reason\":\"Missing reference\"}",
            "{\"enabled\":false,\"reason\":\"Invalid payload\",\"changeReference\":\"REF-001\","
    })
    void invalidStatusChangeReturnsStableClientError(String requestBody) throws Exception {
        mockMvc.perform(patch("/api/v1/admin/accounts/{employeeNo}/status",
                                "TEST-NO-ROLE-001")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ACCOUNT_STATUS_REQUEST"));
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
