package com.ccc.management.identity;

public record AccountStatus(
        String employeeNo,
        String displayName,
        String departmentId,
        boolean enabled) {

    static AccountStatus from(Account account) {
        return new AccountStatus(
                account.employeeNo(),
                account.displayName(),
                account.departmentId(),
                account.enabled());
    }
}
