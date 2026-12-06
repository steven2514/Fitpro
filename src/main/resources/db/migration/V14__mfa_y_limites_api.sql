CREATE TABLE platform_totp_replay (
  identity_id BIGINT NOT NULL PRIMARY KEY,
  last_step BIGINT NOT NULL,
  CONSTRAINT fk_platform_totp_identity FOREIGN KEY (identity_id) REFERENCES global_identity(id)
) ENGINE=InnoDB;

ALTER TABLE gym_attendance ADD CONSTRAINT uq_attendance_receipt_owner UNIQUE (tenant_id,client_id,id);
ALTER TABLE gym_checkin_token ADD COLUMN visit_id BIGINT NULL,
  ADD CONSTRAINT fk_checkin_visit_owner FOREIGN KEY (tenant_id,client_id,visit_id) REFERENCES gym_attendance(tenant_id,client_id,id);

CREATE TABLE api_request_limit (
  operation VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  bucket BIGINT NOT NULL,
  client_key BINARY(32) NOT NULL,
  hits INT NOT NULL,
  PRIMARY KEY (operation,bucket,client_key),
  INDEX ix_request_limit_expiry (bucket)
) ENGINE=InnoDB;
