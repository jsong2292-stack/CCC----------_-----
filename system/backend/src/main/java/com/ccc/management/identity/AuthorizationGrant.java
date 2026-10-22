package com.ccc.management.identity;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;

public record AuthorizationGrant(
        @NotBlank String id,
        @NotNull Role role,
        @NotNull List<@Valid DataScope> scopes,
        @NotNull List<PermissionAction> deniedActions,
        @NotNull Instant validFrom,
        @NotNull Instant validTo,
        @NotBlank String purpose,
        String approvedBy,
        Instant revokedAt,
        String revokedBy) {

    public AuthorizationGrant {
        scopes = scopes == null ? List.of() : List.copyOf(scopes);
        deniedActions = deniedActions == null ? List.of() : List.copyOf(deniedActions);
        revokedBy = revokedBy == null ? null : revokedBy.trim();
        if (validFrom != null && validTo != null && !validTo.isAfter(validFrom)) {
            throw new IllegalArgumentException("Grant validity must end after it starts");
        }
    }

    public boolean activeAt(Instant instant) {
        return revokedAt == null
                && !instant.isBefore(validFrom)
                && !instant.isAfter(validTo);
    }

    public AuthorizationGrant withRevocation(Instant revokedAt, String revokedBy) {
        return new AuthorizationGrant(
                id,
                role,
                scopes,
                deniedActions,
                validFrom,
                validTo,
                purpose,
                approvedBy,
                revokedAt,
                revokedBy);
    }
}
