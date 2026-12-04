ALTER TABLE cliente
  ADD INDEX ix_cliente_tenant_registro (tenant_id, fecha_registro, idCliente);

ALTER TABLE suscripcion
  ADD CONSTRAINT uq_suscripcion_notice_tenant UNIQUE (idSuscripcion, tenant_id),
  ADD INDEX ix_suscripcion_tenant_inicio (tenant_id, fecha_inicio),
  ADD INDEX ix_suscripcion_tenant_vencimiento (tenant_id, estado, fecha_fin, fecha_inicio);

CREATE TABLE tenant_expiry_notice (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL,
  subscription_id INT NOT NULL,
  expires_on DATE NOT NULL,
  status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
  created_at DATETIME(6) NOT NULL,
  claimed_at DATETIME(6),
  finished_at DATETIME(6),
  PRIMARY KEY (id),
  CONSTRAINT uq_expiry_notice_term UNIQUE (tenant_id, subscription_id, expires_on),
  INDEX ix_expiry_notice_queue (tenant_id, status, id),
  CONSTRAINT fk_expiry_notice_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
  CONSTRAINT fk_expiry_notice_subscription FOREIGN KEY (subscription_id, tenant_id)
    REFERENCES suscripcion (idSuscripcion, tenant_id),
  CONSTRAINT ck_expiry_notice_tenant CHECK (tenant_id > 0),
  CONSTRAINT ck_expiry_notice_status CHECK (status IN ('PENDING','SENDING','SENT','UNCONFIRMED','DISCARDED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
