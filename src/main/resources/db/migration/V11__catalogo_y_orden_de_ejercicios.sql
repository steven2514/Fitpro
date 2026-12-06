CREATE TABLE exercise_catalog (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL,
  nombre VARCHAR(100) NOT NULL,
  grupo_muscular VARCHAR(80) NOT NULL,
  descripcion VARCHAR(1000),
  instrucciones TEXT,
  PRIMARY KEY (id),
  INDEX ix_exercise_catalog_tenant_group (tenant_id, grupo_muscular, id),
  CONSTRAINT fk_exercise_catalog_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE ejercicio
  ADD COLUMN grupo_muscular VARCHAR(80),
  ADD COLUMN descripcion VARCHAR(1000),
  ADD COLUMN orden INT,
  ADD CONSTRAINT ck_ejercicio_orden CHECK (orden IS NULL OR orden BETWEEN 1 AND 10000),
  ADD INDEX ix_ejercicio_rutina_orden (tenant_id, Rutina_idRutina, orden, idEjercicio);
