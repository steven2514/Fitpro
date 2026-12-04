ALTER TABLE global_identity
  ADD COLUMN password_hash VARCHAR(60) CHARACTER SET ascii COLLATE ascii_bin,
  ADD COLUMN credential_version BIGINT NOT NULL DEFAULT 0,
  ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE global_legacy_link (
  source VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  legacy_id INT NOT NULL,
  identity_id BIGINT NOT NULL,
  linked_at DATETIME(6) NOT NULL,
  PRIMARY KEY (source, legacy_id),
  INDEX ix_global_legacy_link_identity (identity_id),
  CONSTRAINT fk_global_legacy_link_identity FOREIGN KEY (identity_id) REFERENCES global_identity (id),
  CONSTRAINT ck_global_legacy_link_source CHECK (source IN ('CLIENTE', 'ADMIN', 'ENTRENADOR'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE global_oidc_link (
  issuer VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  subject VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  identity_id BIGINT NOT NULL,
  linked_at DATETIME(6) NOT NULL,
  PRIMARY KEY (issuer, subject),
  INDEX ix_global_oidc_link_identity (identity_id),
  CONSTRAINT fk_global_oidc_link_identity FOREIGN KEY (identity_id) REFERENCES global_identity (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE global_password_reset (
  token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  identity_id BIGINT NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  consumed_at DATETIME(6),
  PRIMARY KEY (token_hash),
  INDEX ix_global_reset_identity (identity_id, consumed_at),
  INDEX ix_global_reset_expiry (expires_at),
  CONSTRAINT fk_global_reset_identity FOREIGN KEY (identity_id) REFERENCES global_identity (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE tenant_invitation (
  token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id BIGINT NOT NULL,
  issued_by BIGINT NOT NULL,
  email VARCHAR(254) COLLATE utf8mb4_0900_as_cs NOT NULL,
  role VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  consumed_at DATETIME(6),
  PRIMARY KEY (token_hash),
  INDEX ix_tenant_invitation_email (tenant_id, email, consumed_at),
  INDEX ix_tenant_invitation_issuer (issued_by),
  INDEX ix_tenant_invitation_expiry (expires_at),
  CONSTRAINT fk_tenant_invitation_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
  CONSTRAINT fk_tenant_invitation_issuer FOREIGN KEY (issued_by) REFERENCES global_identity (id),
  CONSTRAINT ck_tenant_invitation_role CHECK (role IN ('TRAINER', 'MEMBER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
