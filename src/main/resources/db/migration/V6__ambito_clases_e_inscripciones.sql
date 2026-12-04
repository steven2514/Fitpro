-- El valor de ámbito 0 identifica las filas históricas sin asignar tenant_id.
-- Las claves compuestas comparan ese ámbito incluso cuando tenant_id es NULL.
ALTER TABLE cliente
  ADD COLUMN enrollment_scope BIGINT GENERATED ALWAYS AS (COALESCE(tenant_id, 0)) STORED,
  ADD CONSTRAINT uq_cliente_enrollment_scope UNIQUE (idCliente, enrollment_scope);

ALTER TABLE entrenador
  ADD COLUMN class_scope BIGINT GENERATED ALWAYS AS (COALESCE(tenant_id, 0)) STORED,
  ADD CONSTRAINT uq_entrenador_class_scope UNIQUE (idEntrenador, class_scope);

ALTER TABLE clase
  ADD COLUMN tenant_id BIGINT,
  ADD COLUMN enrollment_scope BIGINT GENERATED ALWAYS AS (COALESCE(tenant_id, 0)) STORED,
  ADD CONSTRAINT uq_clase_enrollment_scope UNIQUE (idClase, enrollment_scope),
  ADD INDEX ix_clase_tenant_schedule (tenant_id, dia_semana, hora, idClase),
  ADD INDEX ix_clase_tenant_trainer (tenant_id, Entrenador_idEntrenador),
  ADD CONSTRAINT fk_clase_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
  ADD CONSTRAINT fk_clase_trainer_scope FOREIGN KEY (Entrenador_idEntrenador, enrollment_scope)
    REFERENCES entrenador (idEntrenador, class_scope),
  ADD CONSTRAINT ck_clase_tenant_schedule CHECK (
    tenant_id IS NULL OR (tenant_id > 0
      AND nombre IS NOT NULL
      AND capacidad IS NOT NULL AND capacidad > 0
      AND dia_semana IS NOT NULL AND dia_semana IN ('MONDAY','TUESDAY','WEDNESDAY','THURSDAY','FRIDAY','SATURDAY','SUNDAY')
      AND hora IS NOT NULL AND hora >= '00:00:00' AND hora < '24:00:00'
      AND duracion_minutos IS NOT NULL AND duracion_minutos BETWEEN 1 AND 1440)
  );

ALTER TABLE cliente_has_clase
  ADD COLUMN tenant_id BIGINT,
  ADD COLUMN enrollment_scope BIGINT GENERATED ALWAYS AS (COALESCE(tenant_id, 0)) STORED,
  ADD INDEX ix_enrollment_tenant_class (tenant_id, Clase_idClase, Cliente_idCliente),
  ADD CONSTRAINT fk_enrollment_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
  ADD CONSTRAINT fk_enrollment_client_scope FOREIGN KEY (Cliente_idCliente, enrollment_scope)
    REFERENCES cliente (idCliente, enrollment_scope),
  ADD CONSTRAINT fk_enrollment_class_scope FOREIGN KEY (Clase_idClase, enrollment_scope)
    REFERENCES clase (idClase, enrollment_scope),
  ADD CONSTRAINT ck_enrollment_tenant CHECK (tenant_id IS NULL OR tenant_id > 0);
