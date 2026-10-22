package com.ccc.management.identity;

import java.util.Map;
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

    public Map<String, BusinessEditorAppointment> appointments() {
        return Map.copyOf(appointments);
    }
}
