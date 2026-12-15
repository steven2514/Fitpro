CREATE TABLE personal_workout (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    identity_id BIGINT NOT NULL,
    revision INT NOT NULL DEFAULT 1 CHECK (revision > 0),
    name VARCHAR(100) NOT NULL,
    method ENUM('HEAVY_DUTY','HYPERTROPHY','STRENGTH','CUSTOM') NOT NULL,
    weekly_plan JSON NOT NULL CHECK (JSON_TYPE(weekly_plan) = 'ARRAY' AND JSON_LENGTH(weekly_plan) = 7),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_personal_workout_owner (identity_id, tenant_id, updated_at, id),
    CONSTRAINT fk_personal_workout_membership FOREIGN KEY (identity_id, tenant_id)
        REFERENCES tenant_membership (identity_id, tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
