-- Las filas históricas permanecen sin gimnasio ni identidad hasta verificar su procedencia.
ALTER TABLE cliente
  ADD COLUMN tenant_id BIGINT,
  ADD COLUMN global_identity_id BIGINT,
  ADD COLUMN legacy_documento VARCHAR(30)
    GENERATED ALWAYS AS (IF(tenant_id IS NULL, documento, NULL)) STORED,
  ADD CONSTRAINT uq_cliente_legacy_documento UNIQUE (legacy_documento),
  ADD CONSTRAINT uq_cliente_tenant_documento UNIQUE (tenant_id, documento),
  ADD CONSTRAINT uq_cliente_tenant_identity UNIQUE (tenant_id, global_identity_id),
  ADD INDEX ix_cliente_tenant_id (tenant_id, idCliente),
  ADD CONSTRAINT fk_cliente_membership FOREIGN KEY (global_identity_id, tenant_id)
    REFERENCES tenant_membership (identity_id, tenant_id),
  ADD CONSTRAINT ck_cliente_tenant_profile CHECK (
    (tenant_id IS NULL AND global_identity_id IS NULL)
    OR (tenant_id IS NOT NULL AND global_identity_id IS NOT NULL AND email IS NULL AND password IS NULL)
  );

-- El índice original puede tener nombre distinto si se creó con Hibernate.
SET @legacy_document_indexes = (
  SELECT GROUP_CONCAT(CONCAT('DROP INDEX `', REPLACE(INDEX_NAME, '`', '``'), '`') SEPARATOR ', ')
  FROM (
    SELECT INDEX_NAME
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'cliente'
      AND NON_UNIQUE = 0
      AND INDEX_NAME <> 'PRIMARY'
    GROUP BY INDEX_NAME
    HAVING COUNT(*) = 1 AND MAX(LOWER(COLUMN_NAME)) = 'documento'
  ) AS standalone_indexes
);
SET @drop_legacy_document_indexes = IF(@legacy_document_indexes IS NULL,
  'DO 0', CONCAT('ALTER TABLE cliente ', @legacy_document_indexes));
PREPARE drop_legacy_document_indexes FROM @drop_legacy_document_indexes;
EXECUTE drop_legacy_document_indexes;
DEALLOCATE PREPARE drop_legacy_document_indexes;

ALTER TABLE entrenador
  ADD COLUMN tenant_id BIGINT,
  ADD COLUMN global_identity_id BIGINT,
  ADD CONSTRAINT uq_entrenador_tenant_identity UNIQUE (tenant_id, global_identity_id),
  ADD INDEX ix_entrenador_tenant_id (tenant_id, idEntrenador),
  ADD CONSTRAINT fk_entrenador_membership FOREIGN KEY (global_identity_id, tenant_id)
    REFERENCES tenant_membership (identity_id, tenant_id),
  ADD CONSTRAINT ck_entrenador_tenant_profile CHECK (
    (tenant_id IS NULL AND global_identity_id IS NULL)
    OR (tenant_id IS NOT NULL AND global_identity_id IS NOT NULL AND email IS NULL AND password IS NULL)
  );
