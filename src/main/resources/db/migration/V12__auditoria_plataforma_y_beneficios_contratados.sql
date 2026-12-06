CREATE TABLE platform_audit (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  actor_id BIGINT NOT NULL,
  tenant_id BIGINT NULL,
  identity_id BIGINT NULL,
  action VARCHAR(40) NOT NULL,
  state_before VARCHAR(32) NULL,
  state_after VARCHAR(32) NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_platform_audit_actor FOREIGN KEY (actor_id) REFERENCES global_identity (id),
  CONSTRAINT fk_platform_audit_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
  CONSTRAINT fk_platform_audit_identity FOREIGN KEY (identity_id) REFERENCES global_identity (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE suscripcion ADD COLUMN beneficios_contratados TEXT NULL;
ALTER TABLE suscripcion ADD COLUMN beneficios_registrados BOOLEAN NOT NULL DEFAULT FALSE;