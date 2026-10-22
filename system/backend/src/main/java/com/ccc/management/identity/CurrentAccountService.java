package com.ccc.management.identity;

import java.time.Instant;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
@Profile("!prod")
public class CurrentAccountService {

    private final AccountRepository accountRepository;

    public CurrentAccountService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    public CurrentAccount requireCurrentAccount() {
        Account account = requireActiveAccount();
        return new CurrentAccount(
                account.employeeNo(),
                account.displayName(),
                account.departmentId(),
                account.activeRolesAt(Instant.now()));
    }

    public Account requireActiveAccount() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedEmployee principal)) {
            throw new IllegalStateException("An authenticated employee is required");
        }
        return accountRepository.findByEmployeeNo(principal.employeeNo())
                .filter(Account::enabled)
                .orElseThrow(() -> new IllegalStateException("Authenticated account is no longer active"));
    }

    public record CurrentAccount(
            String employeeNo,
            String displayName,
            String departmentId,
            List<Role> roles) {
    }
}
