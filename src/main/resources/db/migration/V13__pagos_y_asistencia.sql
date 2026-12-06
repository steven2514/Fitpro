ALTER TABLE suscripcion ADD CONSTRAINT uq_payment_subscription_client UNIQUE (idSuscripcion, tenant_id, idCliente);

CREATE TABLE gym_payment (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  client_id INT NOT NULL,
  subscription_id INT NOT NULL,
  request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  amount DECIMAL(15,2) NOT NULL,
  method ENUM('CASH','TRANSFER','CARD','OTHER') NOT NULL,
  received_on DATE NOT NULL,
  created_at DATETIME(6) NOT NULL,
  created_by BIGINT NOT NULL,
  voided_at DATETIME(6),
  voided_by BIGINT,
  void_reason VARCHAR(200),
  CONSTRAINT ux_payment_request UNIQUE (tenant_id, request_key),
  CONSTRAINT fk_payment_subscription FOREIGN KEY (subscription_id, tenant_id, client_id)
    REFERENCES suscripcion (idSuscripcion, tenant_id, idCliente),
  CONSTRAINT fk_payment_actor FOREIGN KEY (created_by) REFERENCES global_identity (id),
  CONSTRAINT fk_payment_void_actor FOREIGN KEY (voided_by) REFERENCES global_identity (id),
  CONSTRAINT ck_payment_amount CHECK (amount > 0),
  CONSTRAINT ck_payment_void CHECK ((voided_at IS NULL AND voided_by IS NULL AND void_reason IS NULL)
    OR (voided_at IS NOT NULL AND voided_by IS NOT NULL AND void_reason IS NOT NULL)),
  INDEX ix_payment_tenant_day (tenant_id, received_on, id),
  INDEX ix_payment_subscription (tenant_id, subscription_id, voided_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE gym_attendance (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  client_id INT NOT NULL,
  request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  check_in DATETIME(6) NOT NULL,
  check_out DATETIME(6),
  local_day DATE NOT NULL,
  entry_by BIGINT NOT NULL,
  exit_by BIGINT,
  voided_at DATETIME(6),
  voided_by BIGINT,
  void_reason VARCHAR(200),
  open_client INT GENERATED ALWAYS AS (CASE WHEN check_out IS NULL AND voided_at IS NULL THEN client_id END) STORED,
  CONSTRAINT ux_attendance_request UNIQUE (tenant_id, request_key),
  CONSTRAINT ux_attendance_open UNIQUE (tenant_id, open_client),
  CONSTRAINT fk_attendance_client FOREIGN KEY (client_id, tenant_id) REFERENCES cliente (idCliente, enrollment_scope),
  CONSTRAINT fk_attendance_entry FOREIGN KEY (entry_by) REFERENCES global_identity (id),
  CONSTRAINT fk_attendance_exit FOREIGN KEY (exit_by) REFERENCES global_identity (id),
  CONSTRAINT fk_attendance_void FOREIGN KEY (voided_by) REFERENCES global_identity (id),
  CONSTRAINT ck_attendance_exit CHECK ((check_out IS NULL AND exit_by IS NULL) OR
    (check_out IS NOT NULL AND exit_by IS NOT NULL AND check_out >= check_in)),
  CONSTRAINT ck_attendance_void CHECK ((voided_at IS NULL AND voided_by IS NULL AND void_reason IS NULL)
    OR (voided_at IS NOT NULL AND voided_by IS NOT NULL AND void_reason IS NOT NULL)),
  INDEX ix_attendance_day (tenant_id, local_day, id),
  INDEX ix_attendance_client (tenant_id, client_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE gym_checkin_token (
  token_hash BINARY(32) NOT NULL PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  client_id INT NOT NULL,
  issued_by BIGINT NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  consumed_at DATETIME(6),
  CONSTRAINT fk_checkin_client FOREIGN KEY (client_id, tenant_id) REFERENCES cliente (idCliente, enrollment_scope),
  CONSTRAINT fk_checkin_actor FOREIGN KEY (issued_by) REFERENCES global_identity (id),
  INDEX ix_checkin_expiry (tenant_id, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
