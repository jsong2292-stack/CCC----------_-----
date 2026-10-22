package com.ccc.management.identity;

import java.time.Instant;

public record BusinessEditorAppointment(
        String appointmentId,
        String employeeNo,
        Role role,
        DataScope scope,
        String purpose,
        Instant validFrom,
        Instant validTo,
        String approvalReference,
        String approvedBy,
        Instant approvedAt,
        Instant revokedAt,
        String revokedBy,
        String revocationReason,
        String revocationReference) {

    public BusinessEditorAppointment(
            String appointmentId,
            String employeeNo,
            Role role,
            DataScope scope,
            String purpose,
            Instant validFrom,
            Instant validTo,
            String approvalReference,
            String approvedBy,
            Instant approvedAt) {
        this(appointmentId, employeeNo, role, scope, purpose, validFrom, validTo,
                approvalReference, approvedBy, approvedAt, null, null, null, null);
    }

    public BusinessEditorAppointment {
        revokedBy = revokedBy == null ? null : revokedBy.trim();
        revocationReason = revocationReason == null ? null : revocationReason.trim();
        revocationReference =
                revocationReference == null ? null : revocationReference.trim();
    }

    public boolean revoked() {
        return revokedAt != null;
    }

    public BusinessEditorAppointment withRevocation(
            Instant revokedAt,
            String revokedBy,
            String revocationReason,
            String revocationReference) {
        return new BusinessEditorAppointment(
                appointmentId,
                employeeNo,
                role,
                scope,
                purpose,
                validFrom,
                validTo,
                approvalReference,
                approvedBy,
                approvedAt,
                revokedAt,
                revokedBy,
                revocationReason,
                revocationReference);
    }
}
