CREATE TABLE workout_session (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    identity_id BIGINT NOT NULL,
    status ENUM('ACTIVE','PAUSED','FINISHED','ENDED_EARLY','CANCELLED') NOT NULL,
    open_slot TINYINT GENERATED ALWAYS AS (CASE WHEN status IN ('ACTIVE','PAUSED') THEN 1 ELSE NULL END) STORED,
    revision INT NOT NULL DEFAULT 1 CHECK (revision > 0),
    started_at DATETIME(6) NOT NULL,
    running_since DATETIME(6) NULL,
    ended_at DATETIME(6) NULL,
    effective_millis BIGINT NOT NULL DEFAULT 0 CHECK (effective_millis >= 0),
    planned_snapshot JSON NOT NULL,
    journal JSON NOT NULL,
    CONSTRAINT fk_workout_session_member FOREIGN KEY (identity_id, tenant_id)
        REFERENCES tenant_membership (identity_id, tenant_id),
    UNIQUE KEY uq_workout_session_open (identity_id, tenant_id, open_slot),
    UNIQUE KEY uq_workout_session_scope (identity_id, tenant_id, id),
    INDEX ix_workout_session_history (identity_id, tenant_id, ended_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE workout_session_command (
    identity_id BIGINT NOT NULL,
    tenant_id BIGINT NOT NULL,
    request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    session_id BIGINT NOT NULL,
    fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (identity_id, tenant_id, request_key),
    INDEX ix_workout_command_session (identity_id, tenant_id, session_id),
    CONSTRAINT fk_workout_command_session FOREIGN KEY (identity_id, tenant_id, session_id)
        REFERENCES workout_session (identity_id, tenant_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE workout_exercise_history (
    identity_id BIGINT NOT NULL,
    tenant_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    exercise_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    position INT NOT NULL,
    ended_at DATETIME(6) NOT NULL,
    completed_sets JSON NOT NULL,
    PRIMARY KEY (identity_id, tenant_id, session_id, position),
    INDEX ix_workout_exercise_history (identity_id, tenant_id, exercise_key, ended_at, session_id),
    CONSTRAINT fk_exercise_history_session FOREIGN KEY (identity_id, tenant_id, session_id)
        REFERENCES workout_session (identity_id, tenant_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
