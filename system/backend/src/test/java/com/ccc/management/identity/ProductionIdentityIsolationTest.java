package com.ccc.management.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ccc.management.identity.audit.JdbcAuditEventRecorder;
import com.ccc.management.identity.audit.InMemoryAuditEventRecorder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"prod", "mysql"})
class ProductionIdentityIsolationTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void doesNotRegisterTheAuthorizationDecisionProbeInProduction() {
        assertThat(applicationContext.getBeanNamesForType(AuthorizationController.class))
                .isEmpty();
    }

    @Test
    void doesNotAcceptTheTestIdentityHeaderInProduction() throws Exception {
        mockMvc.perform(get("/api/v1/me")
                        .header("X-Test-Employee-No", "TEST-EDITOR-001"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void doesNotRegisterInMemoryIdentityOrAuthorizationComponentsInProduction() {
        assertThat(applicationContext.getBeanNamesForType(
                ConfiguredAccountRepository.class)).isEmpty();
        assertThat(applicationContext.getBeanNamesForType(CurrentAccountService.class)).isEmpty();
        assertThat(applicationContext.getBeanNamesForType(CurrentAccountController.class)).isEmpty();
        assertThat(applicationContext.getBeanNamesForType(AuthorizationService.class)).isEmpty();
        assertThat(applicationContext.getBeanNamesForType(JdbcAccountRepository.class))
                .hasSize(1);
        assertThat(applicationContext.getBeanNamesForType(JdbcBusinessEditorAppointmentRepository.class))
                .hasSize(1);
        assertThat(applicationContext.getBeanNamesForType(JdbcAuditEventRecorder.class))
                .hasSize(1);
    }

    @Test
    void doesNotRegisterAnyBusinessEditorAdministrationAdapterInProduction() {
        assertThat(applicationContext.getBeanNamesForType(
                BusinessEditorAppointmentController.class)).isEmpty();
        assertThat(applicationContext.getBeanNamesForType(
                BusinessEditorAppointmentService.class)).isEmpty();
        assertThat(applicationContext.getBeanNamesForType(
                InMemoryBusinessEditorAppointmentRepository.class)).isEmpty();
        assertThat(applicationContext.getBeanNamesForType(
                InMemoryAuditEventRecorder.class)).isEmpty();
    }

    @Test
    void doesNotRegisterAccountManagementInProduction() {
        assertThat(applicationContext.getBeanNamesForType(
                AccountManagementController.class)).isEmpty();
        assertThat(applicationContext.getBeanNamesForType(
                AccountManagementService.class)).isEmpty();
    }

    @Test
    void rejectsBusinessEditorAdministrationInProduction() throws Exception {
        mockMvc.perform(post("/api/v1/admin/business-editor-appointments")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void rejectsAccountManagementInProduction() throws Exception {
        mockMvc.perform(patch("/api/v1/admin/accounts/{employeeNo}/status", "TEST-ACCOUNT-001")
                        .with(csrf())
                        .header("X-Test-Employee-No", "TEST-ADMIN-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }
}
