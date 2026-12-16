ALTER TABLE transfers ADD COLUMN settles_authorization_hold BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE authorizations (
    simulation_run_id VARCHAR(64) NOT NULL,
    id VARCHAR(64) NOT NULL,
    network_id VARCHAR(64) NOT NULL,
    from_institution VARCHAR(64) NOT NULL,
    from_account VARCHAR(64) NOT NULL,
    to_institution VARCHAR(64) NOT NULL,
    to_account VARCHAR(64) NOT NULL,
    currency CHAR(3) NOT NULL,
    authorized_amount NUMERIC(22,8) NOT NULL CHECK (authorized_amount > 0),
    captured_amount NUMERIC(22,8) NOT NULL CHECK (captured_amount >= 0),
    voided_amount NUMERIC(22,8) NOT NULL CHECK (voided_amount >= 0),
    state VARCHAR(32) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    expiry_due BOOLEAN NOT NULL DEFAULT FALSE,
    provenance VARCHAR(32) NOT NULL DEFAULT 'SYNTHETIC' CHECK (provenance = 'SYNTHETIC'),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (simulation_run_id, id),
    CHECK (
        (state IN ('AUTHORIZED', 'PARTIALLY_CAPTURED') AND captured_amount + voided_amount < authorized_amount)
        OR (state IN ('CAPTURED', 'VOIDED', 'EXPIRED') AND captured_amount + voided_amount = authorized_amount)
    )
);

CREATE TABLE authorization_captures (
    simulation_run_id VARCHAR(64) NOT NULL,
    authorization_id VARCHAR(64) NOT NULL,
    transfer_id VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128),
    amount NUMERIC(22,8) NOT NULL CHECK (amount > 0),
    final_capture BOOLEAN NOT NULL,
    outcome VARCHAR(16) NOT NULL CHECK (outcome IN ('PENDING', 'UNKNOWN', 'COMPLETED', 'REJECTED')),
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (simulation_run_id, transfer_id),
    FOREIGN KEY (simulation_run_id, authorization_id) REFERENCES authorizations (simulation_run_id, id),
    UNIQUE (simulation_run_id, authorization_id, idempotency_key)
);

CREATE UNIQUE INDEX uk_authorization_unsettled_capture
    ON authorization_captures (simulation_run_id, authorization_id)
    WHERE outcome IN ('PENDING', 'UNKNOWN');
CREATE UNIQUE INDEX uk_authorization_original_capture_transfer
    ON authorization_captures (transfer_id) WHERE idempotency_key IS NOT NULL;

CREATE TABLE authorization_events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    simulation_run_id VARCHAR(64) NOT NULL,
    authorization_id VARCHAR(64) NOT NULL,
    operation VARCHAR(16) NOT NULL,
    key_scope VARCHAR(64),
    idempotency_key VARCHAR(128),
    fingerprint TEXT,
    response TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    virtual_at TIMESTAMPTZ NOT NULL,
    FOREIGN KEY (simulation_run_id, authorization_id) REFERENCES authorizations (simulation_run_id, id),
    UNIQUE (simulation_run_id, key_scope, idempotency_key)
);
