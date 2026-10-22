package com.ccc.management.identity;

import java.util.Optional;

public interface IdentityProviderPort {

    Optional<ResolvedIdentity> resolveTestIdentity(String employeeNo);
}
