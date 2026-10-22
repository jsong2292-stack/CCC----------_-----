ALTER TABLE authorization_grant
    ADD COLUMN revoked_at DATETIME(6) NULL;

ALTER TABLE authorization_grant
    ADD COLUMN revoked_by_employee_no VARCHAR(64) NULL;

CREATE INDEX idx_authorization_grant_user_revoked
    ON authorization_grant (user_id, revoked_at);

ALTER TABLE business_editor_appointment
    ADD COLUMN revocation_reason VARCHAR(1000) NULL;

ALTER TABLE business_editor_appointment
    ADD COLUMN revocation_reference VARCHAR(255) NULL;
