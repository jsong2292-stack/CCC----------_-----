package com.ccc.management.identity;

import com.ccc.management.identity.audit.AuditEvent;
import com.ccc.management.identity.audit.AuditEventRecorder;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!prod")
public class BusinessEditorAppointmentService {

    private final AuthorizationService authorizationService;
    private final CurrentAccountService currentAccountService;
    private final AccountRepository accountRepository;
    private final BusinessEditorAppointmentRepository appointmentRepository;
    private final AuditEventRecorder auditEventRecorder;

    public BusinessEditorAppointmentService(
            AuthorizationService authorizationService,
            CurrentAccountService currentAccountService,
            AccountRepository accountRepository,
            BusinessEditorAppointmentRepository appointmentRepository,
            AuditEventRecorder auditEventRecorder) {
        this.authorizationService = authorizationService;
        this.currentAccountService = currentAccountService;
        this.accountRepository = accountRepository;
        this.appointmentRepository = appointmentRepository;
        this.auditEventRecorder = auditEventRecorder;
    }

    @Transactional(noRollbackFor = {
            AuthorizationDeniedException.class,
            BusinessEditorCandidateUnavailableException.class,
            InvalidAuthorizationRequestException.class
    })
    public BusinessEditorAppointment add(BusinessEditorAppointmentRequest request) {
        CurrentAccountService.CurrentAccount approver =
                currentAccountService.requireCurrentAccount();
        authorizationService.require(
                PermissionAction.BUSINESS_EDITOR_ADD,
                new DataScope(DataScopeType.ALL, null));

        DataScope scope;
        try {
            scope = request.scope();
            validateScope(scope);
        } catch (InvalidAuthorizationRequestException exception) {
            recordRejected(approver, request, "INVALID_SCOPE");
            throw exception;
        }

        Account candidate = accountRepository.findByEmployeeNo(request.employeeNo())
                .filter(Account::enabled)
                .orElse(null);
        if (candidate == null) {
            recordRejected(approver, request, "CANDIDATE_UNAVAILABLE");
            throw new BusinessEditorCandidateUnavailableException();
        }

        Instant approvedAt = Instant.now();
        if (!request.validTo().isAfter(request.validFrom())) {
            recordRejected(approver, request, "INVALID_VALIDITY_RANGE");
            throw new InvalidAuthorizationRequestException(
                    "Authorization must end after it starts");
        }
        if (!request.validTo().isAfter(approvedAt)) {
            recordRejected(approver, request, "AUTHORIZATION_EXPIRED");
            throw new InvalidAuthorizationRequestException(
                    "Authorization must not already be expired");
        }

        String appointmentId = "BEA-" + UUID.randomUUID();
        String purpose = request.purpose().trim();
        String approvalReference = request.approvalReference().trim();
        var appointment = new BusinessEditorAppointment(
                appointmentId,
                candidate.employeeNo(),
                Role.BUSINESS_EDITOR,
                scope,
                purpose,
                request.validFrom(),
                request.validTo(),
                approvalReference,
                approver.employeeNo(),
                approvedAt);
        var grant = new AuthorizationGrant(
                appointmentId,
                Role.BUSINESS_EDITOR,
                List.of(scope),
                List.of(),
                request.validFrom(),
                request.validTo(),
                purpose,
                approver.employeeNo(),
                null,
                null);

        accountRepository.addGrant(candidate.employeeNo(), grant);
        appointmentRepository.save(appointment);
        auditEventRecorder.record(new AuditEvent(
                UUID.randomUUID().toString(),
                approvedAt,
                approver.employeeNo(),
                PermissionAction.BUSINESS_EDITOR_ADD.name(),
                "BUSINESS_EDITOR_APPOINTMENT",
                appointmentId,
                "SUCCESS",
                Map.of(
                        "employeeNo", candidate.employeeNo(),
                        "role", Role.BUSINESS_EDITOR.name(),
                        "scopeType", scope.type().name(),
                        "scopeValue", scope.value() == null ? "" : scope.value(),
                        "approvalReference", approvalReference,
                        "validFrom", appointment.validFrom().toString(),
                        "validTo", appointment.validTo().toString())));
        return appointment;
    }

    @Transactional(noRollbackFor = {
            AuthorizationDeniedException.class,
            BusinessEditorAppointmentNotFoundException.class,
            BusinessEditorAppointmentStateException.class
    })
    public BusinessEditorAppointment revoke(
            String appointmentId,
            BusinessEditorRevocationRequest request) {
        CurrentAccountService.CurrentAccount approver =
                currentAccountService.requireCurrentAccount();
        authorizationService.require(
                PermissionAction.BUSINESS_EDITOR_REVOKE,
                new DataScope(DataScopeType.ALL, null));

        BusinessEditorAppointment appointment = appointmentRepository
                .findByIdForUpdate(appointmentId)
                .orElseGet(() -> {
                    recordRevocationRejected(
                            approver.employeeNo(),
                            appointmentId,
                            request.revocationReference(),
                            "APPOINTMENT_NOT_FOUND");
                    throw new BusinessEditorAppointmentNotFoundException();
                });
        if (appointment.revoked()) {
            recordRevocationRejected(
                    approver.employeeNo(),
                    appointmentId,
                    request.revocationReference(),
                    "ALREADY_REVOKED");
            throw new BusinessEditorAppointmentStateException();
        }

        Instant revokedAt = Instant.now();
        String reason = request.reason().trim();
        String revocationReference = request.revocationReference().trim();
        boolean grantRevoked = accountRepository.revokeGrant(
                appointment.employeeNo(),
                appointment.appointmentId(),
                revokedAt,
                approver.employeeNo());
        if (!grantRevoked) {
            recordRevocationRejected(
                    approver.employeeNo(),
                    appointmentId,
                    revocationReference,
                    "AUTHORIZATION_NOT_ACTIVE");
            throw new BusinessEditorAppointmentStateException();
        }

        if (!appointmentRepository.markRevoked(
                appointmentId,
                revokedAt,
                approver.employeeNo(),
                reason,
                revocationReference)) {
            throw new IllegalStateException("Could not persist business editor revocation");
        }

        BusinessEditorAppointment revoked = appointment.withRevocation(
                revokedAt,
                approver.employeeNo(),
                reason,
                revocationReference);
        auditEventRecorder.record(new AuditEvent(
                UUID.randomUUID().toString(),
                revokedAt,
                approver.employeeNo(),
                PermissionAction.BUSINESS_EDITOR_REVOKE.name(),
                "BUSINESS_EDITOR_APPOINTMENT",
                appointmentId,
                "SUCCESS",
                Map.of(
                        "employeeNo", appointment.employeeNo(),
                        "reason", reason,
                        "revocationReference", revocationReference)));
        return revoked;
    }

    public List<BusinessEditorAppointment> findAll() {
        authorizationService.require(
                PermissionAction.BUSINESS_EDITOR_READ,
                new DataScope(DataScopeType.ALL, null));
        return appointmentRepository.findAll();
    }

    private static void validateScope(DataScope scope) {
        if (scope.type() != DataScopeType.PRODUCT_CATEGORY
                && scope.type() != DataScopeType.DEPARTMENT) {
            throw new InvalidAuthorizationRequestException(
                    "Business editor scope must be a product category or department");
        }
    }

    private void recordRejected(
            CurrentAccountService.CurrentAccount approver,
            BusinessEditorAppointmentRequest request,
            String reason) {
        auditEventRecorder.record(new AuditEvent(
                UUID.randomUUID().toString(),
                Instant.now(),
                approver.employeeNo(),
                PermissionAction.BUSINESS_EDITOR_ADD.name(),
                "BUSINESS_EDITOR_APPOINTMENT",
                "NOT_CREATED",
                "REJECTED",
                Map.of(
                        "employeeNo", request.employeeNo().trim(),
                        "reason", reason,
                        "scopeType", String.valueOf(request.scopeType()),
                        "scopeValue", request.scopeValue() == null
                                ? ""
                                : request.scopeValue().trim(),
                        "approvalReference", request.approvalReference().trim())));
    }

    private void recordRevocationRejected(
            String actorEmployeeNo,
            String appointmentId,
            String revocationReference,
            String reason) {
        auditEventRecorder.record(new AuditEvent(
                UUID.randomUUID().toString(),
                Instant.now(),
                actorEmployeeNo,
                PermissionAction.BUSINESS_EDITOR_REVOKE.name(),
                "BUSINESS_EDITOR_APPOINTMENT",
                appointmentId,
                "REJECTED",
                Map.of(
                        "reason", reason,
                        "revocationReference",
                        revocationReference == null ? "" : revocationReference.trim())));
    }
}
