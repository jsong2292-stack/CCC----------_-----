package com.ccc.management.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record BusinessEditorAppointmentRequest(
        @NotBlank String employeeNo,
        @NotNull DataScopeType scopeType,
        String scopeValue,
        @NotBlank String purpose,
        @NotNull Instant validFrom,
        @NotNull Instant validTo,
        @NotBlank String approvalReference) {

    public DataScope scope() {
        try {
            return new DataScope(scopeType, scopeValue);
        } catch (IllegalArgumentException exception) {
            throw new InvalidAuthorizationRequestException(exception.getMessage());
        }
    }
}
