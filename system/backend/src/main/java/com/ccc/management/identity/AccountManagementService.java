package com.ccc.management.identity;

import com.ccc.management.identity.audit.AuditEvent;
import com.ccc.management.identity.audit.AuditEventRecorder;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!prod")
public class AccountManagementService {

    private final AuthorizationService authorizationService;
    private final CurrentAccountService currentAccountService;
    private final AccountRepository accountRepository;
    private final AuditEventRecorder auditEventRecorder;

    public AccountManagementService(
            AuthorizationService authorizationService,
            CurrentAccountService currentAccountService,
            AccountRepository accountRepository,
            AuditEventRecorder auditEventRecorder) {
        this.authorizationService = authorizationService;
        this.currentAccountService = currentAccountService;
        this.accountRepository = accountRepository;
        this.auditEventRecorder = auditEventRecorder;
    }

    @Transactional(noRollbackFor = {
            AuthorizationDeniedException.class,
            AccountNotFoundException.class,
            AccountSelfDisableException.class,
            AccountStatusConflictException.class
    })
    public AccountStatus changeStatus(
            String employeeNo,
            AccountStatusChangeRequest request) {
        CurrentAccountService.CurrentAccount actor =
                currentAccountService.requireCurrentAccount();
        authorizationService.require(
                PermissionAction.ACCOUNT_MANAGE,
                new DataScope(DataScopeType.ALL, null));

        String normalizedEmployeeNo = employeeNo == null ? "" : employeeNo.trim();
        if (!request.enabled() && actor.employeeNo().equals(normalizedEmployeeNo)) {
            recordRejected(
                    actor.employeeNo(),
                    normalizedEmployeeNo,
                    request,
                    "SELF_DISABLE_FORBIDDEN");
            throw new AccountSelfDisableException();
        }

        Instant changedAt = Instant.now();
        AccountStatusUpdate update = accountRepository.updateEnabledStatus(
                normalizedEmployeeNo,
                request.enabled(),
                changedAt);
        if (update.outcome() == AccountStatusUpdate.Outcome.NOT_FOUND) {
            recordRejected(
                    actor.employeeNo(),
                    normalizedEmployeeNo,
                    request,
                    "ACCOUNT_NOT_FOUND");
            throw new AccountNotFoundException();
        }
        if (update.outcome() == AccountStatusUpdate.Outcome.UNCHANGED) {
            recordRejected(
                    actor.employeeNo(),
                    normalizedEmployeeNo,
                    request,
                    "STATUS_UNCHANGED");
            throw new AccountStatusConflictException();
        }

        auditEventRecorder.record(new AuditEvent(
                UUID.randomUUID().toString(),
                changedAt,
                actor.employeeNo(),
                PermissionAction.ACCOUNT_MANAGE.name(),
                "ACCOUNT",
                update.account().employeeNo(),
                "SUCCESS",
                Map.of(
                        "enabled", Boolean.toString(update.account().enabled()),
                        "reason", request.reason().trim(),
                        "changeReference", request.changeReference().trim())));
        return update.account();
    }

    public AccountStatus findStatus(String employeeNo) {
        authorizationService.require(
                PermissionAction.ACCOUNT_MANAGE,
                new DataScope(DataScopeType.ALL, null));
        String normalizedEmployeeNo = employeeNo == null ? "" : employeeNo.trim();
        return accountRepository.findByEmployeeNo(normalizedEmployeeNo)
                .map(AccountStatus::from)
                .orElseThrow(AccountNotFoundException::new);
    }

    private void recordRejected(
            String actorEmployeeNo,
            String employeeNo,
            AccountStatusChangeRequest request,
            String reason) {
        auditEventRecorder.record(new AuditEvent(
                UUID.randomUUID().toString(),
                Instant.now(),
                actorEmployeeNo,
                PermissionAction.ACCOUNT_MANAGE.name(),
                "ACCOUNT",
                employeeNo,
                "REJECTED",
                Map.of(
                        "enabled", Boolean.toString(request.enabled()),
                        "reason", reason,
                        "changeReference", request.changeReference().trim())));
    }
}
