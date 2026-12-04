# MySQL 8.4 y Flyway

Las migraciones versionadas están en [db/migration](../src/main/resources/db/migration).
Hibernate usa `ddl-auto=validate`. Flyway se ejecuta antes de Hibernate al iniciar y el baseline
automático y la operación `clean` están deshabilitados.

## Base nueva

1. Crea una base vacía en MySQL 8.4 con `utf8mb4` y `utf8mb4_0900_ai_ci`.
2. Configura `DB_URL`, `DB_USER` y `DB_PASSWORD` mediante el entorno. Utiliza un almacén de
   secretos en entornos compartidos y TLS con verificación de identidad para conexiones remotas.
3. El arranque aplica V1 y V2. V1 crea las tablas InnoDB y la clave primaria compuesta de
   inscripciones. V2 reconoce la clave existente. Comprueba ambos registros en
   `flyway_schema_history` antes de habilitar tráfico.
4. Para separar privilegios, configura `SPRING_FLYWAY_URL`, `SPRING_FLYWAY_USER` y
   `SPRING_FLYWAY_PASSWORD` con una cuenta de migración, o aplica las migraciones desde un
   proceso independiente. En este último caso usa `SPRING_FLYWAY_ENABLED=false` en la aplicación
   una vez verificado el esquema. Hibernate seguirá validando.

## Esquema heredado

[fitpro_db.sql](fitpro_db.sql) conserva el esquema histórico usado en la prueba. Si la base
proviene de otra versión o fue generada por Hibernate, compara primero tablas, columnas, tipos,
índices y referencias con V1. Ensaya también el arranque con `prod` sobre una restauración
desechable. Las variantes incompatibles requieren una migración específica.

1. Detén las escrituras durante la ventana de cambio. Toma una copia consistente de datos y
   estructura, verifica que se puede restaurar y registra los recuentos por tabla.
2. Confirma que la base seleccionada es la esperada y carece de historial Flyway. Comprueba
   si existen pares de inscripción duplicados.

   ~~~sql
   SELECT Cliente_idCliente, Clase_idClase, COUNT(*) AS cantidad
   FROM cliente_has_clase
   GROUP BY Cliente_idCliente, Clase_idClase
   HAVING COUNT(*) > 1;
   ~~~

3. Si aparecen duplicados, conserva la copia y detén el cambio para reconciliarlos con un
   procedimiento autorizado. V2 rechaza duplicados y conserva las filas.
4. Comprobada la compatibilidad, registra **explícitamente** el baseline en la versión 1.
   Con Flyway CLI compatible con Flyway 11, configura `FLYWAY_URL`, `FLYWAY_USER` y
   `FLYWAY_PASSWORD` mediante un medio seguro y ejecuta desde la raíz del repositorio.

   ~~~bash
   flyway -locations=filesystem:src/main/resources/db/migration -baselineVersion=1 baseline
   flyway -locations=filesystem:src/main/resources/db/migration migrate
   flyway -locations=filesystem:src/main/resources/db/migration validate
   ~~~

5. Comprueba el baseline en 1 y V2 exitosa en el historial. Verifica la clave compuesta y los
   recuentos y arranca con `prod`. V2 conserva una clave primaria que ya cubra las dos columnas,
   incluso en orden inverso.

## Recuperación

MySQL confirma DDL de forma implícita. Si falla una migración, mantén las escrituras detenidas
e inspecciona el historial y el esquema efectivo. Ensaya el diagnóstico sobre una copia.
Restaura la copia previa en una base separada, verifica recuentos e integridad y comprueba que
la versión anterior de la aplicación arranca. Cambia la conexión solo después de validar la
restauración, si se requiere volver al estado anterior.

Usa `repair` solo tras resolver la causa y comprobar qué cambios quedaron aplicados. Ajusta el
historial y no revierte DDL. Mantén inmutables las migraciones publicadas y corrige un cambio ya
registrado con una migración nueva.

## Pruebas

`./mvnw verify` ejecuta la suite H2 sin Docker. `./mvnw -Pmysql-it verify` ejecuta además
Testcontainers con MySQL 8.4 desechable. GitHub Actions activa ese perfil y falla si no puede
levantar el contenedor o alguna prueba falla.
