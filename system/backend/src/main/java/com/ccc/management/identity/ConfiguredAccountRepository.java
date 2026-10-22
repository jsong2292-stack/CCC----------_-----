package com.ccc.management.identity;

import com.ccc.management.config.ApplicationProperties;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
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
}
