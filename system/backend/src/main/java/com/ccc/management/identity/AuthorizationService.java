package com.ccc.management.identity;

import com.ccc.management.identity.audit.AuditEvent;
import com.ccc.management.identity.audit.AuditEventRecorder;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("!prod")
public class AuthorizationService {

    private static final Map<Role, Set<PermissionAction>> ROLE_ACTIONS = roleActions();
    private static final Set<PermissionAction> GLOBAL_ONLY_ACTIONS = EnumSet.of(
            PermissionAction.ACCOUNT_MANAGE,
            PermissionAction.BUSINESS_EDITOR_ADD,
            PermissionAction.BUSINESS_EDITOR_READ,
            PermissionAction.BUSINESS_EDITOR_REVOKE,
            PermissionAction.CONFIG_MANAGE);

    private final CurrentAccountService currentAccountService;
    private final AuditEventRecorder auditEventRecorder;

    public AuthorizationService(
            CurrentAccountService currentAccountService,
            AuditEventRecorder auditEventRecorder) {
        this.currentAccountService = currentAccountService;
        this.auditEventRecorder = auditEventRecorder;
    }

    public AuthorizationDecision decide(PermissionAction action, DataScope requestedScope) {
        return decide(action, List.of(requestedScope));
    }

    public AuthorizationDecision decide(PermissionAction action, List<DataScope> requestedScopes) {
        Account account = currentAccountService.requireActiveAccount();
        return decide(account, action, requestedScopes, Instant.now());
    }

    AuthorizationDecision decide(
            Account account,
            PermissionAction action,
            List<DataScope> requestedScopes,
            Instant now) {
        if (requestedScopes == null || requestedScopes.isEmpty()) {
            return AuthorizationDecision.deny();
        }

        var activeGrants = account.grants().stream()
                .filter(grant -> grant.activeAt(now))
                .toList();

        boolean explicitlyDenied = activeGrants.stream()
                .anyMatch(grant -> grant.deniedActions().contains(action)
                        && grant.scopes().stream()
                                .anyMatch(grantedScope -> requestedScopes.stream()
                                        .anyMatch(requestedScope -> matches(
                                                grantedScope, requestedScope))));
        if (explicitlyDenied) {
            return AuthorizationDecision.deny();
        }

        if (GLOBAL_ONLY_ACTIONS.contains(action)
                && (requestedScopes.size() != 1
                        || requestedScopes.getFirst().type() != DataScopeType.ALL)) {
            return AuthorizationDecision.deny();
        }

        var actionGrants = activeGrants.stream()
                .filter(grant -> ROLE_ACTIONS.getOrDefault(grant.role(), Set.of()).contains(action))
                .toList();
        boolean allowed = requestedScopes.stream()
                .allMatch(requestedScope -> actionGrants.stream()
                        .flatMap(grant -> grant.scopes().stream())
                        .anyMatch(grantedScope -> matches(grantedScope, requestedScope)));
        return allowed ? AuthorizationDecision.grant() : AuthorizationDecision.deny();
    }

    public void require(PermissionAction action, DataScope requestedScope) {
        require(action, List.of(requestedScope));
    }

    public void require(PermissionAction action, List<DataScope> requestedScopes) {
        Account account = currentAccountService.requireActiveAccount();
        AuthorizationDecision decision =
                decide(account, action, requestedScopes, Instant.now());
        if (!decision.allowed()) {
            auditEventRecorder.record(new AuditEvent(
                    UUID.randomUUID().toString(),
                    Instant.now(),
                    account.employeeNo(),
                    action.name(),
                    "DATA_SCOPE",
                    scopeDescription(requestedScopes),
                    "DENIED",
                    Map.of("reason", "ROLE_OR_DATA_SCOPE_MISMATCH")));
            throw new AuthorizationDeniedException();
        }
    }

    private static boolean matches(DataScope granted, DataScope requested) {
        if (granted.type() == DataScopeType.ALL) {
            return true;
        }
        return granted.type() == requested.type()
                && Objects.equals(granted.value(), requested.value());
    }

    private static String scopeDescription(List<DataScope> requestedScopes) {
        if (requestedScopes == null || requestedScopes.isEmpty()) {
            return "";
        }
        return requestedScopes.stream()
                .map(scope -> scope.type() + ":" + Objects.toString(scope.value(), ""))
                .collect(Collectors.joining(","));
    }

    private static Map<Role, Set<PermissionAction>> roleActions() {
        var actions = new EnumMap<Role, Set<PermissionAction>>(Role.class);
        actions.put(Role.EMPLOYEE, EnumSet.of(
                PermissionAction.CERTIFICATE_READ,
                PermissionAction.FILE_READ,
                PermissionAction.FILE_PREVIEW,
                PermissionAction.FILE_DOWNLOAD,
                PermissionAction.EXPORT_REQUEST));
        actions.put(Role.BUSINESS_EDITOR, EnumSet.of(
                PermissionAction.CERTIFICATE_READ,
                PermissionAction.CERTIFICATE_CREATE,
                PermissionAction.CERTIFICATE_UPDATE,
                PermissionAction.CERTIFICATE_SUBMIT,
                PermissionAction.FILE_READ,
                PermissionAction.FILE_PREVIEW,
                PermissionAction.FILE_DOWNLOAD,
                PermissionAction.EXPORT_REQUEST));
        actions.put(Role.REVIEW_PUBLISHER, EnumSet.of(
                PermissionAction.CERTIFICATE_READ,
                PermissionAction.CERTIFICATE_APPROVE,
                PermissionAction.CERTIFICATE_PUBLISH,
                PermissionAction.FILE_READ,
                PermissionAction.FILE_PREVIEW,
                PermissionAction.FILE_DOWNLOAD,
                PermissionAction.EXPORT_REQUEST));
        actions.put(Role.BUSINESS_SCOPE_ADMIN, EnumSet.of(
                PermissionAction.CERTIFICATE_READ,
                PermissionAction.ROLE_ASSIGN,
                PermissionAction.FILE_READ));
        actions.put(Role.SYSTEM_ADMIN, EnumSet.of(
                PermissionAction.CERTIFICATE_READ,
                PermissionAction.FILE_READ,
                PermissionAction.FILE_DOWNLOAD,
                PermissionAction.EXPORT_APPROVE,
                PermissionAction.ACCOUNT_MANAGE,
                PermissionAction.ROLE_ASSIGN,
                PermissionAction.BUSINESS_EDITOR_ADD,
                PermissionAction.BUSINESS_EDITOR_READ,
                PermissionAction.BUSINESS_EDITOR_REVOKE,
                PermissionAction.AUDIT_READ,
                PermissionAction.CONFIG_MANAGE));
        actions.put(Role.AUDITOR, EnumSet.of(
                PermissionAction.CERTIFICATE_READ,
                PermissionAction.AUDIT_READ,
                PermissionAction.EXPORT_REQUEST));
        return Map.copyOf(actions);
    }
}
