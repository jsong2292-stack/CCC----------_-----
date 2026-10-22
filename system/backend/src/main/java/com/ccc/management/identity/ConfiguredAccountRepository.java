package com.ccc.management.identity;

import com.ccc.management.config.ApplicationProperties;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!prod & !mysql")
public class ConfiguredAccountRepository implements AccountRepository {

    private final ConcurrentMap<String, Account> accountsByEmployeeNo = new ConcurrentHashMap<>();

    public ConfiguredAccountRepository(ApplicationProperties properties) {
        for (Account account : properties.security().testIdentities()) {
            Account previous = accountsByEmployeeNo.putIfAbsent(account.employeeNo(), account);
            if (previous != null) {
                throw new IllegalStateException(
                        "Duplicate test employee number: " + account.employeeNo());
            }
        }
    }

    @Override
    public Optional<Account> findByEmployeeNo(String employeeNo) {
        if (employeeNo == null || employeeNo.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(accountsByEmployeeNo.get(employeeNo.trim()));
    }

    @Override
    public void addGrant(String employeeNo, AuthorizationGrant grant) {
        if (employeeNo == null || employeeNo.isBlank()) {
            throw new IllegalArgumentException("Employee number is required");
        }
        String normalizedEmployeeNo = employeeNo.trim();
        accountsByEmployeeNo.compute(normalizedEmployeeNo, (key, account) -> {
            if (account == null) {
                throw new IllegalArgumentException("Account does not exist");
            }
            return account.withGrant(grant);
        });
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
        AtomicBoolean revoked = new AtomicBoolean();
        accountsByEmployeeNo.computeIfPresent(employeeNo.trim(), (key, account) -> {
            List<AuthorizationGrant> updatedGrants = account.grants().stream()
                    .map(grant -> {
                        if (grant.id().equals(grantId) && grant.revokedAt() == null) {
                            revoked.set(true);
                            return grant.withRevocation(revokedAt, revokedBy);
                        }
                        return grant;
                    })
                    .toList();
            return revoked.get() ? account.withGrants(updatedGrants) : account;
        });
        return revoked.get();
    }

    @Override
    public synchronized AccountStatusUpdate updateEnabledStatus(
            String employeeNo,
            boolean enabled,
            Instant updatedAt) {
        if (employeeNo == null || employeeNo.isBlank()) {
            return AccountStatusUpdate.notFound();
        }
        String normalizedEmployeeNo = employeeNo.trim();
        Account account = accountsByEmployeeNo.get(normalizedEmployeeNo);
        if (account == null) {
            return AccountStatusUpdate.notFound();
        }
        AccountStatus currentStatus = AccountStatus.from(account);
        if (account.enabled() == enabled) {
            return AccountStatusUpdate.unchanged(currentStatus);
        }
        Account updated = account.withEnabled(enabled);
        accountsByEmployeeNo.put(normalizedEmployeeNo, updated);
        return AccountStatusUpdate.updated(AccountStatus.from(updated));
    }
}
