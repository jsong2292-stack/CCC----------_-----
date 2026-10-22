package com.ccc.management.identity;

import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!prod")
@ConditionalOnProperty(
        prefix = "app.security",
        name = "test-identity-enabled",
        havingValue = "true")
public class TestIdentityProvider implements IdentityProviderPort {

    private final AccountRepository accountRepository;

    public TestIdentityProvider(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Override
    public Optional<ResolvedIdentity> resolveTestIdentity(String employeeNo) {
        return accountRepository.findByEmployeeNo(employeeNo)
                .filter(Account::enabled)
                .map(account -> new ResolvedIdentity(
                        account.employeeNo(),
                        account.displayName(),
                        account.departmentId()));
    }
}
