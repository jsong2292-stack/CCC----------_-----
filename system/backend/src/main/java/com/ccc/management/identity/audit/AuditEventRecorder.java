package com.ccc.management.identity.audit;

public interface AuditEventRecorder {

    void record(AuditEvent event);
}
