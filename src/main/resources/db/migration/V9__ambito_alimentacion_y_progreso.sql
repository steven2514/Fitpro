ALTER TABLE alimentacion
  ADD COLUMN tenant_id BIGINT,
  ADD COLUMN client_scope BIGINT GENERATED ALWAYS AS (COALESCE(tenant_id, 0)) STORED,
  ADD INDEX ix_alimentacion_tenant_cliente (tenant_id, idCliente, idAlimentacion),
  ADD CONSTRAINT fk_alimentacion_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
  ADD CONSTRAINT fk_alimentacion_cliente_scope FOREIGN KEY (idCliente, client_scope)
    REFERENCES cliente (idCliente, enrollment_scope),
  ADD CONSTRAINT ck_alimentacion_tenant_details CHECK (
    tenant_id IS NULL OR (tenant_id > 0 AND idCliente IS NOT NULL AND tipo_comida IS NOT NULL
      AND calorias IS NOT NULL AND calorias BETWEEN 0 AND 10000
      AND proteinas_gramos IS NOT NULL AND proteinas_gramos BETWEEN 0 AND 1000
      AND carbohidratos_gramos IS NOT NULL AND carbohidratos_gramos BETWEEN 0 AND 1000
      AND grasas_gramos IS NOT NULL AND grasas_gramos BETWEEN 0 AND 1000)
  );

ALTER TABLE registro_peso
  ADD COLUMN tenant_id BIGINT,
  ADD COLUMN client_scope BIGINT GENERATED ALWAYS AS (COALESCE(tenant_id, 0)) STORED,
  ADD CONSTRAINT uq_registro_peso_tenant_cliente_fecha UNIQUE (tenant_id, idCliente, fecha),
  ADD CONSTRAINT fk_registro_peso_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
  ADD CONSTRAINT fk_registro_peso_cliente_scope FOREIGN KEY (idCliente, client_scope)
    REFERENCES cliente (idCliente, enrollment_scope),
  ADD CONSTRAINT ck_registro_peso_tenant_measurement CHECK (
    tenant_id IS NULL OR (tenant_id > 0 AND peso > 0 AND peso <= 700 AND altura BETWEEN 0.40 AND 2.80)
  );

CREATE TABLE tenant_progress_access (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL,
  client_id INT NOT NULL,
  recipient_identity_id BIGINT NOT NULL,
  purpose VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  revoked_at DATETIME(6),
  PRIMARY KEY (id),
  CONSTRAINT uq_progress_access_recipient UNIQUE (tenant_id, client_id, recipient_identity_id),
  CONSTRAINT fk_progress_access_client FOREIGN KEY (client_id, tenant_id)
    REFERENCES cliente (idCliente, enrollment_scope),
  CONSTRAINT fk_progress_access_membership FOREIGN KEY (recipient_identity_id, tenant_id)
    REFERENCES tenant_membership (identity_id, tenant_id),
  CONSTRAINT ck_progress_access_tenant CHECK (tenant_id > 0),
  CONSTRAINT ck_progress_access_purpose CHECK (purpose IN ('COACHING','OPERATIONAL_SUPPORT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
