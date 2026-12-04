-- Los esquemas creados por V1 o por Hibernate pueden tener ya la clave.
-- Si hay duplicados, MySQL rechaza el ALTER y conserva todas las filas.
SET @clave_inscripciones = (
    SELECT GROUP_CONCAT(LOWER(COLUMN_NAME) ORDER BY SEQ_IN_INDEX)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'cliente_has_clase'
      AND INDEX_NAME = 'PRIMARY'
);
SET @ddl_inscripciones = IF(
    @clave_inscripciones IN ('cliente_idcliente,clase_idclase', 'clase_idclase,cliente_idcliente'),
    'DO 0',
    'ALTER TABLE cliente_has_clase ADD PRIMARY KEY (Cliente_idCliente, Clase_idClase)'
);
PREPARE ddl_inscripciones FROM @ddl_inscripciones;
EXECUTE ddl_inscripciones;
DEALLOCATE PREPARE ddl_inscripciones;
