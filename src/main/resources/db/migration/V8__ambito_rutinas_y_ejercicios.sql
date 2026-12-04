-- La clave de ámbito vuelve comparables las filas históricas, que conservan tenant_id nulo.
ALTER TABLE rutina
  ADD COLUMN tenant_id BIGINT,
  ADD COLUMN workout_scope BIGINT GENERATED ALWAYS AS (COALESCE(tenant_id, 0)) STORED,
  ADD CONSTRAINT uq_rutina_workout_scope UNIQUE (idRutina, workout_scope),
  ADD INDEX ix_rutina_tenant_cliente (tenant_id, idCliente, idRutina),
  ADD INDEX ix_rutina_tenant_entrenador (tenant_id, Entrenador_idEntrenador, idRutina),
  ADD CONSTRAINT fk_rutina_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
  ADD CONSTRAINT fk_rutina_cliente_scope FOREIGN KEY (idCliente, workout_scope)
    REFERENCES cliente (idCliente, enrollment_scope),
  ADD CONSTRAINT fk_rutina_entrenador_scope FOREIGN KEY (Entrenador_idEntrenador, workout_scope)
    REFERENCES entrenador (idEntrenador, class_scope),
  ADD CONSTRAINT ck_rutina_tenant_details CHECK (
    tenant_id IS NULL OR (tenant_id > 0 AND idCliente IS NOT NULL AND nombre IS NOT NULL)
  );

ALTER TABLE ejercicio
  ADD COLUMN tenant_id BIGINT,
  ADD COLUMN workout_scope BIGINT GENERATED ALWAYS AS (COALESCE(tenant_id, 0)) STORED,
  ADD INDEX ix_ejercicio_tenant_rutina (tenant_id, Rutina_idRutina, idEjercicio),
  ADD CONSTRAINT fk_ejercicio_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
  ADD CONSTRAINT fk_ejercicio_rutina_scope FOREIGN KEY (Rutina_idRutina, workout_scope)
    REFERENCES rutina (idRutina, workout_scope),
  ADD CONSTRAINT ck_ejercicio_tenant_details CHECK (
    tenant_id IS NULL OR (
      tenant_id > 0 AND Rutina_idRutina IS NOT NULL
      AND series IS NOT NULL AND series BETWEEN 1 AND 1000
      AND repeticiones IS NOT NULL AND repeticiones BETWEEN 1 AND 10000
      AND descanso_segundos IS NOT NULL AND descanso_segundos BETWEEN 0 AND 86400
    )
  );
