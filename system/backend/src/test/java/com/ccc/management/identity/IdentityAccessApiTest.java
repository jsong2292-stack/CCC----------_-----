package com.ccc.management.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ccc.management.identity.audit.InMemoryAuditEventRecorder;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
class IdentityAccessApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryAuditEventRecorder auditEventRecorder;

    @Autowired
    private InMemoryBusinessEditorAppointmentRepository appointmentRepository;

    @Autowired
    private AuthorizationService authorizationService;

    @Test
    void rejectsAnonymousAccessToCurrentIdentity() throws Exception {
        mockMvc.perform(get("/api/v1/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void resolvesKnownActiveIdentityFromTestAdapter() throws Exception {
        mockMvc.perform(get("/api/v1/me")
                        .header("X-Test-Employee-No", "TEST-EDITOR-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeNo").value("TEST-EDITOR-001"))
                .andExpect(jsonPath("$.displayName").value("Test Editor One"))
                .andExpect(jsonPath("$.departmentId").value("DEPT-TEST-01"))
                .andExpect(jsonPath("$.roles[0]").value("BUSINESS_EDITOR"));
    }

    @Test
    void allowsAnActionInsideTheGrantedDataScope() throws Exception {
        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", "TEST-EDITOR-001")
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));
    }

    @Test
    void rejectsAnActionOutsideTheGrantedDataScope() throws Exception {
        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", "TEST-EDITOR-001")
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-B"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORIZATION_DENIED"));
    }

    @Test
    void rejectsAnActionWhenTheUserHasNoMatchingRole() throws Exception {
        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", "TEST-NO-ROLE-001")
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORIZATION_DENIED"));
    }

    @Test
    void explicitDenyOverridesAnAllowingRole() throws Exception {
        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", "TEST-DENIED-EDITOR-001")
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORIZATION_DENIED"));
    }

    @Test
    void requiresGlobalScopeForAddingBusinessEditors() throws Exception {
        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", "TEST-LIMITED-ADMIN-001")
                        .queryParam("action", "BUSINESS_EDITOR_ADD")
                        .queryParam("scopeType", "ALL"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORIZATION_DENIED"));
    }

    @Test
    void ordinaryBusinessEditorCannotAddAnotherBusinessEditor() throws Exception {
        int auditCountBefore = auditEventRecorder.events().size();
        int appointmentCountBefore = appointmentRepository.appointments().size();

        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-EDITOR-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validAppointmentRequest("TEST-BUSINESS-EDITOR-CANDIDATE-001")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORIZATION_DENIED"));

        assertThat(auditEventRecorder.events()).hasSize(auditCountBefore + 1);
        assertThat(auditEventRecorder.events().getLast())
                .satisfies(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-EDITOR-001");
                    assertThat(event.action()).isEqualTo("BUSINESS_EDITOR_ADD");
                    assertThat(event.result()).isEqualTo("DENIED");
                });
        assertThat(appointmentRepository.appointments()).hasSize(appointmentCountBefore);
    }

    @Test
    void scopedAdministratorCannotAddAnotherBusinessEditor() throws Exception {
        int auditCountBefore = auditEventRecorder.events().size();
        int appointmentCountBefore = appointmentRepository.appointments().size();

        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-LIMITED-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validAppointmentRequest("TEST-BUSINESS-EDITOR-CANDIDATE-001")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORIZATION_DENIED"));

        assertThat(auditEventRecorder.events()).hasSize(auditCountBefore + 1);
        assertThat(auditEventRecorder.events().getLast())
                .satisfies(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-LIMITED-ADMIN-001");
                    assertThat(event.action()).isEqualTo("BUSINESS_EDITOR_ADD");
                    assertThat(event.result()).isEqualTo("DENIED");
                });
        assertThat(appointmentRepository.appointments()).hasSize(appointmentCountBefore);
    }

    @Test
    void unknownCandidateDoesNotLeakAccountExistenceOrCreateAuthorization() throws Exception {
        int auditCountBefore = auditEventRecorder.events().size();
        int appointmentCountBefore = appointmentRepository.appointments().size();

        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validAppointmentRequest("TEST-UNKNOWN-CANDIDATE-001")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BUSINESS_EDITOR_CANDIDATE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Candidate account is unavailable"));

        assertThat(auditEventRecorder.events()).hasSize(auditCountBefore + 1);
        assertThat(auditEventRecorder.events().getLast())
                .satisfies(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-ADMIN-001");
                    assertThat(event.result()).isEqualTo("REJECTED");
                    assertThat(event.details()).containsEntry("reason", "CANDIDATE_UNAVAILABLE");
                });
        assertThat(appointmentRepository.appointments()).hasSize(appointmentCountBefore);
    }

    @Test
    void disabledCandidateDoesNotLeakAccountExistenceOrCreateAuthorization() throws Exception {
        int auditCountBefore = auditEventRecorder.events().size();
        int appointmentCountBefore = appointmentRepository.appointments().size();

        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validAppointmentRequest("TEST-DISABLED-001")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BUSINESS_EDITOR_CANDIDATE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Candidate account is unavailable"));

        assertThat(auditEventRecorder.events()).hasSize(auditCountBefore + 1);
        assertThat(auditEventRecorder.events().getLast())
                .satisfies(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-ADMIN-001");
                    assertThat(event.result()).isEqualTo("REJECTED");
                    assertThat(event.details()).containsEntry("reason", "CANDIDATE_UNAVAILABLE");
                });
        assertThat(appointmentRepository.appointments()).hasSize(appointmentCountBefore);
    }

    @ParameterizedTest
    @MethodSource("invalidAppointmentRequests")
    void invalidAppointmentDoesNotCreateAuthorizationOrAudit(
            String scopeType,
            String scopeValueJson,
            String validFrom,
            String validTo) throws Exception {
        int auditCountBefore = auditEventRecorder.events().size();
        int appointmentCountBefore = appointmentRepository.appointments().size();

        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(appointmentRequest(
                                "TEST-BUSINESS-EDITOR-CANDIDATE-001",
                                scopeType,
                                scopeValueJson,
                                validFrom,
                                validTo)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AUTHORIZATION_REQUEST"));

        assertThat(auditEventRecorder.events()).hasSize(auditCountBefore + 1);
        assertThat(auditEventRecorder.events().getLast())
                .satisfies(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-ADMIN-001");
                    assertThat(event.result()).isEqualTo("REJECTED");
                    assertThat(event.details().get("reason"))
                            .isIn("INVALID_SCOPE", "INVALID_VALIDITY_RANGE", "AUTHORIZATION_EXPIRED");
                });
        assertThat(appointmentRepository.appointments()).hasSize(appointmentCountBefore);
    }

    @Test
    void invalidAppointmentFieldsReturnAStableClientError() throws Exception {
        int auditCountBefore = auditEventRecorder.events().size();
        int appointmentCountBefore = appointmentRepository.appointments().size();

        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "employeeNo": "TEST-BUSINESS-EDITOR-CANDIDATE-001",
                                  "scopeType": "PRODUCT_CATEGORY",
                                  "scopeValue": "PRODUCT-CATEGORY-A",
                                  "purpose": " ",
                                  "validFrom": "2026-01-01T00:00:00Z",
                                  "validTo": "2099-12-31T23:59:59Z",
                                  "approvalReference": "APPROVAL-TEST-INVALID"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AUTHORIZATION_REQUEST"));

        assertThat(auditEventRecorder.events()).hasSize(auditCountBefore);
        assertThat(appointmentRepository.appointments()).hasSize(appointmentCountBefore);
    }

    @Test
    void malformedAppointmentPayloadReturnsAStableClientError() throws Exception {
        int auditCountBefore = auditEventRecorder.events().size();
        int appointmentCountBefore = appointmentRepository.appointments().size();

        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "employeeNo": "TEST-BUSINESS-EDITOR-CANDIDATE-001",
                                  "scopeType": "NOT_A_DATA_SCOPE",
                                  "scopeValue": "PRODUCT-CATEGORY-A",
                                  "purpose": "Maintain certificates for product category A",
                                  "validFrom": "2026-01-01T00:00:00Z",
                                  "validTo": "2099-12-31T23:59:59Z",
                                  "approvalReference": "APPROVAL-TEST-INVALID"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AUTHORIZATION_REQUEST"));

        assertThat(auditEventRecorder.events()).hasSize(auditCountBefore);
        assertThat(appointmentRepository.appointments()).hasSize(appointmentCountBefore);
    }

    private static java.util.stream.Stream<Arguments> invalidAppointmentRequests() {
        return java.util.stream.Stream.of(
                Arguments.of("ALL", "null",
                        "2026-01-01T00:00:00Z", "2099-12-31T23:59:59Z"),
                Arguments.of("RECORD_COLLECTION", "\"RECORD-A\"",
                        "2026-01-01T00:00:00Z", "2099-12-31T23:59:59Z"),
                Arguments.of("PRODUCT_CATEGORY", "\"PRODUCT-CATEGORY-A\"",
                        "2026-01-01T00:00:00Z", "2020-12-31T23:59:59Z"),
                Arguments.of("PRODUCT_CATEGORY", "\"PRODUCT-CATEGORY-A\"",
                        "2099-12-31T23:59:59Z", "2099-01-01T00:00:00Z"));
    }

    @Test
    void administratorAddsABusinessEditorAndTheGrantTakesEffectImmediately() throws Exception {
        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "employeeNo": "TEST-BUSINESS-EDITOR-CANDIDATE-001",
                                  "scopeType": "PRODUCT_CATEGORY",
                                  "scopeValue": "PRODUCT-CATEGORY-A",
                                  "purpose": "Maintain certificates for product category A",
                                  "validFrom": "2026-01-01T00:00:00Z",
                                  "validTo": "2099-12-31T23:59:59Z",
                                  "approvalReference": "APPROVAL-TEST-001"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.employeeNo").value("TEST-BUSINESS-EDITOR-CANDIDATE-001"))
                .andExpect(jsonPath("$.role").value("BUSINESS_EDITOR"))
                .andExpect(jsonPath("$.scope.type").value("PRODUCT_CATEGORY"))
                .andExpect(jsonPath("$.scope.value").value("PRODUCT-CATEGORY-A"))
                .andExpect(jsonPath("$.approvedBy").value("TEST-ADMIN-001"))
                .andExpect(jsonPath("$.approvalReference").value("APPROVAL-TEST-001"));

        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", "TEST-BUSINESS-EDITOR-CANDIDATE-001")
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));

        assertThat(auditEventRecorder.events())
                .anySatisfy(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-ADMIN-001");
                    assertThat(event.action()).isEqualTo("BUSINESS_EDITOR_ADD");
                    assertThat(event.targetType()).isEqualTo("BUSINESS_EDITOR_APPOINTMENT");
                    assertThat(event.result()).isEqualTo("SUCCESS");
                    assertThat(event.details())
                            .containsEntry("employeeNo", "TEST-BUSINESS-EDITOR-CANDIDATE-001")
                            .containsEntry("scopeType", "PRODUCT_CATEGORY")
                            .containsEntry("scopeValue", "PRODUCT-CATEGORY-A")
                            .containsEntry("approvalReference", "APPROVAL-TEST-001");
                });
    }

    @Test
    void administratorCanRevokeABusinessEditorAuthorizationImmediately() throws Exception {
        String response = mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "employeeNo": "TEST-BUSINESS-EDITOR-CANDIDATE-REVOKE-001",
                                  "scopeType": "PRODUCT_CATEGORY",
                                  "scopeValue": "PRODUCT-CATEGORY-A",
                                  "purpose": "Maintain certificates for revocation test",
                                  "validFrom": "2026-01-01T00:00:00Z",
                                  "validTo": "2099-12-31T23:59:59Z",
                                  "approvalReference": "APPROVAL-TEST-REVOKE-001"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String appointmentId = JsonPath.read(response, "$.appointmentId");

        mockMvc.perform(get("/api/v1/admin/business-editor-appointments")
                        .header("X-Test-Employee-No", "TEST-ADMIN-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.appointmentId == '%s')]".formatted(appointmentId))
                        .exists());

        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No",
                                "TEST-BUSINESS-EDITOR-CANDIDATE-REVOKE-001")
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));

        mockMvc.perform(post(
                                "/api/v1/admin/business-editor-appointments/%s/revoke"
                                        .formatted(appointmentId))
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reason": "Business assignment ended",
                                  "revocationReference": "REVOCATION-TEST-001"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appointmentId").value(appointmentId))
                .andExpect(jsonPath("$.revokedAt").isNotEmpty())
                .andExpect(jsonPath("$.revokedBy").value("TEST-ADMIN-001"))
                .andExpect(jsonPath("$.revocationReference")
                        .value("REVOCATION-TEST-001"));

        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No",
                                "TEST-BUSINESS-EDITOR-CANDIDATE-REVOKE-001")
                        .queryParam("action", "CERTIFICATE_UPDATE")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORIZATION_DENIED"));

        assertThat(auditEventRecorder.events())
                .anySatisfy(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-ADMIN-001");
                    assertThat(event.action()).isEqualTo("BUSINESS_EDITOR_REVOKE");
                    assertThat(event.targetType())
                            .isEqualTo("BUSINESS_EDITOR_APPOINTMENT");
                    assertThat(event.targetId()).isEqualTo(appointmentId);
                    assertThat(event.result()).isEqualTo("SUCCESS");
                    assertThat(event.details())
                            .containsEntry("employeeNo",
                                    "TEST-BUSINESS-EDITOR-CANDIDATE-REVOKE-001")
                            .containsEntry("revocationReference", "REVOCATION-TEST-001");
                });
    }

    @Test
    void ordinaryBusinessEditorCannotRevokeAnAuthorization() throws Exception {
        int auditCountBefore = auditEventRecorder.events().size();

        mockMvc.perform(post(
                                "/api/v1/admin/business-editor-appointments/{appointmentId}/revoke",
                                "BEA-TEST-NOT-ALLOWED")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-EDITOR-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(revocationRequest("REVOCATION-TEST-DENIED-001")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORIZATION_DENIED"));

        assertThat(auditEventRecorder.events()).hasSize(auditCountBefore + 1);
        assertThat(auditEventRecorder.events().getLast())
                .satisfies(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-EDITOR-001");
                    assertThat(event.action()).isEqualTo("BUSINESS_EDITOR_REVOKE");
                    assertThat(event.result()).isEqualTo("DENIED");
                });
    }

    @Test
    void unknownBusinessEditorAuthorizationCannotBeRevoked() throws Exception {
        int auditCountBefore = auditEventRecorder.events().size();

        mockMvc.perform(post(
                                "/api/v1/admin/business-editor-appointments/{appointmentId}/revoke",
                                "BEA-TEST-NOT-FOUND")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(revocationRequest("REVOCATION-TEST-NOT-FOUND-001")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code")
                        .value("BUSINESS_EDITOR_APPOINTMENT_NOT_FOUND"));

        assertThat(auditEventRecorder.events()).hasSize(auditCountBefore + 1);
        assertThat(auditEventRecorder.events().getLast())
                .satisfies(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-ADMIN-001");
                    assertThat(event.action()).isEqualTo("BUSINESS_EDITOR_REVOKE");
                    assertThat(event.targetId()).isEqualTo("BEA-TEST-NOT-FOUND");
                    assertThat(event.result()).isEqualTo("REJECTED");
                    assertThat(event.details())
                            .containsEntry("reason", "APPOINTMENT_NOT_FOUND");
                });
    }

    @Test
    void repeatedBusinessEditorRevocationReturnsConflictWithoutChangingMetadata()
            throws Exception {
        String response = mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validAppointmentRequest(
                                "TEST-BUSINESS-EDITOR-CANDIDATE-REVOKE-001")))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String appointmentId = JsonPath.read(response, "$.appointmentId");

        mockMvc.perform(post(
                                "/api/v1/admin/business-editor-appointments/{appointmentId}/revoke",
                                appointmentId)
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(revocationRequest("REVOCATION-TEST-REPEAT-001")))
                .andExpect(status().isOk());
        BusinessEditorAppointment revoked = appointmentRepository
                .appointments()
                .get(appointmentId);

        mockMvc.perform(post(
                                "/api/v1/admin/business-editor-appointments/{appointmentId}/revoke",
                                appointmentId)
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(revocationRequest("REVOCATION-TEST-REPEAT-002")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("BUSINESS_EDITOR_APPOINTMENT_NOT_ACTIVE"));

        assertThat(appointmentRepository.appointments().get(appointmentId))
                .isEqualTo(revoked);
        assertThat(auditEventRecorder.events().getLast())
                .satisfies(event -> {
                    assertThat(event.actorEmployeeNo()).isEqualTo("TEST-ADMIN-001");
                    assertThat(event.action()).isEqualTo("BUSINESS_EDITOR_REVOKE");
                    assertThat(event.targetId()).isEqualTo(appointmentId);
                    assertThat(event.result()).isEqualTo("REJECTED");
                    assertThat(event.details()).containsEntry("reason", "ALREADY_REVOKED");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "TEST-QUALITY-SYSTEM-ADMIN-001",
            "TEST-QUALITY-SYSTEM-ADMIN-002",
            "TEST-QUALITY-SYSTEM-ADMIN-003",
            "TEST-QUALITY-SYSTEM-ADMIN-004",
            "TEST-QUALITY-SYSTEM-ADMIN-005"
    })
    void namedQualitySystemAdministratorReceivesTheConfirmedRoleCombination(
            String employeeNo) throws Exception {
        mockMvc.perform(get("/api/v1/me")
                        .header("X-Test-Employee-No", employeeNo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(3))
                .andExpect(jsonPath("$.roles[0]").value("BUSINESS_EDITOR"))
                .andExpect(jsonPath("$.roles[1]").value("REVIEW_PUBLISHER"))
                .andExpect(jsonPath("$.roles[2]").value("SYSTEM_ADMIN"));

        for (String action : new String[] {
                "CERTIFICATE_UPDATE",
                "CERTIFICATE_APPROVE",
                "CERTIFICATE_PUBLISH",
                "BUSINESS_EDITOR_ADD"
        }) {
            mockMvc.perform(get("/api/v1/authorization/decisions")
                            .header("X-Test-Employee-No", employeeNo)
                            .queryParam("action", action)
                            .queryParam("scopeType", "ALL"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.allowed").value(true));
        }
    }

    @Test
    void scopedAuditorAndBusinessScopeAdministratorUseTheirGrantedScope() throws Exception {
        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", "TEST-SCOPED-AUDITOR-001")
                        .queryParam("action", "AUDIT_READ")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));

        mockMvc.perform(get("/api/v1/authorization/decisions")
                        .header("X-Test-Employee-No", "TEST-SCOPE-ADMIN-001")
                        .queryParam("action", "ROLE_ASSIGN")
                        .queryParam("scopeType", "PRODUCT_CATEGORY")
                        .queryParam("scopeValue", "PRODUCT-CATEGORY-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));
    }

    @Test
    void actionRequiresEveryScopeDimensionAcrossActiveGrants() {
        Instant now = Instant.parse("2026-10-22T00:00:00Z");
        Account account = new Account(
                "TEST-MULTI-SCOPE-001",
                "Test Multi Scope",
                "DEPT-TEST-01",
                true,
                List.of(
                        new AuthorizationGrant(
                                "GRANT-DEPARTMENT",
                                Role.AUDITOR,
                                List.of(new DataScope(DataScopeType.DEPARTMENT, "DEPT-TEST-01")),
                                List.of(),
                                Instant.parse("2026-01-01T00:00:00Z"),
                                Instant.parse("2099-12-31T23:59:59Z"),
                                "Automated multi-scope test",
                                "TEST-ADMIN-001",
                                null,
                                null),
                        new AuthorizationGrant(
                                "GRANT-PRODUCT",
                                Role.AUDITOR,
                                List.of(new DataScope(
                                        DataScopeType.PRODUCT_CATEGORY,
                                        "PRODUCT-CATEGORY-A")),
                                List.of(),
                                Instant.parse("2026-01-01T00:00:00Z"),
                                Instant.parse("2099-12-31T23:59:59Z"),
                                "Automated multi-scope test",
                                "TEST-ADMIN-001",
                                null,
                                null)));

        assertThat(authorizationService.decide(
                        account,
                        PermissionAction.AUDIT_READ,
                        List.of(
                                new DataScope(DataScopeType.DEPARTMENT, "DEPT-TEST-01"),
                                new DataScope(
                                        DataScopeType.PRODUCT_CATEGORY,
                                        "PRODUCT-CATEGORY-A")),
                        now)
                .allowed()).isTrue();
        assertThat(authorizationService.decide(
                        account,
                        PermissionAction.AUDIT_READ,
                        List.of(
                                new DataScope(DataScopeType.DEPARTMENT, "DEPT-TEST-01"),
                                new DataScope(
                                        DataScopeType.PRODUCT_CATEGORY,
                                        "PRODUCT-CATEGORY-B")),
                        now)
                .allowed()).isFalse();
    }

    private static String validAppointmentRequest(String employeeNo) {
        return appointmentRequest(
                employeeNo,
                "PRODUCT_CATEGORY",
                "\"PRODUCT-CATEGORY-A\"",
                "2026-01-01T00:00:00Z",
                "2099-12-31T23:59:59Z");
    }

    private static String revocationRequest(String revocationReference) {
        return """
                {
                  "reason": "Automated revocation boundary test",
                  "revocationReference": "%s"
                }
                """.formatted(revocationReference);
    }

    private static String appointmentRequest(
            String employeeNo,
            String scopeType,
            String scopeValueJson,
            String validFrom,
            String validTo) {
        return """
                {
                  "employeeNo": "%s",
                  "scopeType": "%s",
                  "scopeValue": %s,
                  "purpose": "Maintain certificates for product category A",
                  "validFrom": "%s",
                  "validTo": "%s",
                  "approvalReference": "APPROVAL-TEST-NEGATIVE"
                }
                """.formatted(employeeNo, scopeType, scopeValueJson, validFrom, validTo);
    }
}
