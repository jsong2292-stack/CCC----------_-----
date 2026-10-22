package com.ccc.management.identity;

import java.util.Optional;

public interface AccountRepository {

    Optional<Account> findByEmployeeNo(String employeeNo);

    void addGrant(String employeeNo, AuthorizationGrant grant);
}
