package com.ccc.management.identity;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

public record Account(
        @NotBlank String employeeNo,
        @NotBlank String displayName,
        @NotBlank String departmentId,
        boolean enabled,
        @Valid @NotNull List<AuthorizationGrant> grants) {

    public Account {
        employeeNo = employeeNo == null ? null : employeeNo.trim();
        displayName = displayName == null ? null : displayName.trim();
        departmentId = departmentId == null ? null : departmentId.trim();
        grants = grants == null ? List.of() : List.copyOf(grants);
    }

    public List<Role> activeRolesAt(Instant instant) {
        return grants.stream()
                .filter(grant -> grant.activeAt(instant))
                .map(AuthorizationGrant::role)
                .distinct()
                .sorted(Comparator.comparing(Enum::name))
                .toList();
    }

    public Account withGrant(AuthorizationGrant grant) {
        var updatedGrants = new java.util.ArrayList<>(grants);
        updatedGrants.add(grant);
        return new Account(employeeNo, displayName, departmentId, enabled, updatedGrants);
    }

    public Account withGrants(List<AuthorizationGrant> updatedGrants) {
        return new Account(employeeNo, displayName, departmentId, enabled, updatedGrants);
    }

    public Account withEnabled(boolean updatedEnabled) {
        return new Account(employeeNo, displayName, departmentId, updatedEnabled, grants);
    }
}
