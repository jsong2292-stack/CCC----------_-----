package com.ccc.management.identity;

import java.util.List;
import java.util.Optional;

public interface BusinessEditorAppointmentRepository {

    void save(BusinessEditorAppointment appointment);

    List<BusinessEditorAppointment> findAll();

    Optional<BusinessEditorAppointment> findByIdForUpdate(String appointmentId);

    boolean markRevoked(
            String appointmentId,
            java.time.Instant revokedAt,
            String revokedBy,
            String revocationReason,
            String revocationReference);
}
