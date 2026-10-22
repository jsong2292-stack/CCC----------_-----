CREATE TABLE app_user (
    id BIGINT NOT NULL AUTO_INCREMENT,
    employee_no VARCHAR(64) NOT NULL,
    sso_subject VARCHAR(255),
    display_name VARCHAR(200) NOT NULL,
    department_id VARCHAR(128) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    authz_version BIGINT NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_app_user_employee_no UNIQUE (employee_no),
    CONSTRAINT uk_app_user_sso_subject UNIQUE (sso_subject)
);

CREATE TABLE authorization_grant (
    grant_id VARCHAR(128) NOT NULL,
    user_id BIGINT NOT NULL,
    role_code VARCHAR(64) NOT NULL,
    purpose VARCHAR(1000) NOT NULL,
    approved_by_employee_no VARCHAR(64),
    valid_from DATETIME(6) NOT NULL,
    valid_to DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (grant_id),
    CONSTRAINT fk_authorization_grant_user
        FOREIGN KEY (user_id) REFERENCES app_user (id)
);

CREATE INDEX idx_authorization_grant_user_validity
    ON authorization_grant (user_id, valid_from, valid_to);

CREATE TABLE authorization_grant_scope (
    grant_id VARCHAR(128) NOT NULL,
    scope_type VARCHAR(64) NOT NULL,
    scope_value VARCHAR(255) NOT NULL DEFAULT '',
    PRIMARY KEY (grant_id, scope_type, scope_value),
    CONSTRAINT fk_authorization_grant_scope_grant
        FOREIGN KEY (grant_id) REFERENCES authorization_grant (grant_id)
);

CREATE TABLE authorization_grant_denied_action (
    grant_id VARCHAR(128) NOT NULL,
    action_code VARCHAR(64) NOT NULL,
    PRIMARY KEY (grant_id, action_code),
    CONSTRAINT fk_authorization_grant_denied_action_grant
        FOREIGN KEY (grant_id) REFERENCES authorization_grant (grant_id)
);

CREATE TABLE business_editor_appointment (
    appointment_id VARCHAR(128) NOT NULL,
    grantee_user_id BIGINT NOT NULL,
    role_code VARCHAR(64) NOT NULL,
    scope_type VARCHAR(64) NOT NULL,
    scope_value VARCHAR(255) NOT NULL DEFAULT '',
    purpose VARCHAR(1000) NOT NULL,
    valid_from DATETIME(6) NOT NULL,
    valid_to DATETIME(6) NOT NULL,
    approval_reference VARCHAR(255) NOT NULL,
    approved_by_employee_no VARCHAR(64) NOT NULL,
    approved_at DATETIME(6) NOT NULL,
    PRIMARY KEY (appointment_id),
    CONSTRAINT uk_business_editor_appointment_reference
        UNIQUE (approval_reference),
    CONSTRAINT fk_business_editor_appointment_grant
        FOREIGN KEY (appointment_id) REFERENCES authorization_grant (grant_id),
    CONSTRAINT fk_business_editor_appointment_grantee
        FOREIGN KEY (grantee_user_id) REFERENCES app_user (id)
);

CREATE INDEX idx_business_editor_appointment_grantee
    ON business_editor_appointment (grantee_user_id, valid_to);

CREATE TABLE audit_event (
    event_id VARCHAR(64) NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    actor_employee_no VARCHAR(64),
    action_code VARCHAR(64) NOT NULL,
    target_type VARCHAR(64) NOT NULL,
    target_id VARCHAR(255),
    result_code VARCHAR(32) NOT NULL,
    details_json LONGTEXT NOT NULL,
    PRIMARY KEY (event_id)
);

CREATE INDEX idx_audit_event_occurred_at
    ON audit_event (occurred_at);

CREATE INDEX idx_audit_event_actor
    ON audit_event (actor_employee_no, occurred_at);

CREATE INDEX idx_audit_event_target
    ON audit_event (target_type, target_id, occurred_at);
