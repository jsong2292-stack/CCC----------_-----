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
        Instant approvedAt) {
}
