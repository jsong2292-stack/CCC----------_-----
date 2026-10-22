package com.ccc.management.identity;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!prod")
@RequestMapping("/api/v1/admin/business-editor-appointments")
public class BusinessEditorAppointmentController {

    private final BusinessEditorAppointmentService appointmentService;

    public BusinessEditorAppointmentController(
            BusinessEditorAppointmentService appointmentService) {
        this.appointmentService = appointmentService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    BusinessEditorAppointment add(
            @Valid @RequestBody BusinessEditorAppointmentRequest request) {
        return appointmentService.add(request);
    }

    @GetMapping
    List<BusinessEditorAppointment> findAll() {
        return appointmentService.findAll();
    }

    @PostMapping("/{appointmentId}/revoke")
    BusinessEditorAppointment revoke(
            @PathVariable String appointmentId,
            @Valid @RequestBody BusinessEditorRevocationRequest request) {
        return appointmentService.revoke(appointmentId, request);
    }
}
