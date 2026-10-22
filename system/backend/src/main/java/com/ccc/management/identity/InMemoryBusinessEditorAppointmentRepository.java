package com.ccc.management.identity;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!prod & !mysql")
public class InMemoryBusinessEditorAppointmentRepository
        implements BusinessEditorAppointmentRepository {

    private final ConcurrentMap<String, BusinessEditorAppointment> appointments =
            new ConcurrentHashMap<>();

    @Override
    public void save(BusinessEditorAppointment appointment) {
        BusinessEditorAppointment previous =
                appointments.putIfAbsent(appointment.appointmentId(), appointment);
        if (previous != null) {
            throw new IllegalStateException("Duplicate business editor appointment");
        }
    }

    @Override
    public List<BusinessEditorAppointment> findAll() {
        return appointments.values().stream()
                .sorted(Comparator
                        .comparing(BusinessEditorAppointment::approvedAt)
                        .thenComparing(BusinessEditorAppointment::appointmentId))
                .toList();
    }

    @Override
    public synchronized Optional<BusinessEditorAppointment> findByIdForUpdate(
            String appointmentId) {
        return Optional.ofNullable(appointments.get(appointmentId));
    }

    @Override
    public synchronized boolean markRevoked(
            String appointmentId,
            Instant revokedAt,
            String revokedBy,
            String revocationReason,
            String revocationReference) {
        BusinessEditorAppointment current = appointments.get(appointmentId);
        if (current == null || current.revoked()) {
            return false;
        }
        appointments.put(appointmentId, current.withRevocation(
                revokedAt,
                revokedBy,
                revocationReason,
                revocationReference));
        return true;
    }

    public Map<String, BusinessEditorAppointment> appointments() {
        return Map.copyOf(appointments);
    }
}
