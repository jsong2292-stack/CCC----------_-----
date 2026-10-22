package com.ccc.management.identity;

import java.time.Instant;
import java.util.Optional;

public interface AccountRepository {

    Optional<Account> findByEmployeeNo(String employeeNo);

    void addGrant(String employeeNo, AuthorizationGrant grant);

    boolean revokeGrant(
            String employeeNo,
            String grantId,
            Instant revokedAt,
            String revokedBy);

    AccountStatusUpdate updateEnabledStatus(
            String employeeNo,
            boolean enabled,
            Instant updatedAt);
}
