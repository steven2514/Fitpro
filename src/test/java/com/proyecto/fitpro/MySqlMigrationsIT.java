package com.proyecto.fitpro;

import com.proyecto.fitpro.model.Cliente;
import com.proyecto.fitpro.model.Suscripcion;
import com.proyecto.fitpro.model.TokenRecuperacion;
import com.proyecto.fitpro.repository.ClienteRepository;
import com.proyecto.fitpro.repository.SuscripcionRepository;
import com.proyecto.fitpro.repository.TokenRecuperacionRepository;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.FileSystemResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class MySqlMigrationsIT {

    @Container
    private final MySQLContainer mysql = new MySQLContainer(MySqlTestImage.name())
        .withDatabaseName("fitpro_db")
        .withUsername("fitpro_test")
        .withUrlParam("sslMode", "DISABLED")
        .withUrlParam("allowPublicKeyRetrieval", "true")
        .withPassword(UUID.randomUUID().toString());

    @Test
    void creaUnaBaseVaciaYArrancaConElPerfilDeProduccion() {
        JdbcTemplate jdbc = jdbc();
        assertThat(jdbc.queryForList("SHOW TABLES")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");

        try (var app = iniciarAplicacion()) {
            assertThat(app.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto"))
                .isEqualTo("validate");
            assertThat(jdbc.queryForList("""
                SELECT version FROM flyway_schema_history
                WHERE success = TRUE AND type = 'SQL' ORDER BY installed_rank
                """, String.class)).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16");
            assertThat(columnasClaveInscripciones(jdbc))
                .containsExactly("cliente_idcliente", "clase_idclase");

            Cliente cliente = new Cliente();
            cliente.setNombre("Cliente");
            cliente.setApellido("Prueba");
            ClienteRepository clientes = app.getBean(ClienteRepository.class);
            int id = clientes.saveAndFlush(cliente).getIdCliente();
            assertThat(clientes.findById(id)).isPresent();
        }
    }

    @Test
    void migraElSqlHeredadoConDatosYConservaLasRelaciones() {
        cargarEsquemaHeredado();
        JdbcTemplate jdbc = jdbc();
        assertThat(columnasClaveInscripciones(jdbc)).isEmpty();
        insertarInscripcionHeredada(jdbc);
        jdbc.update("""
            INSERT INTO alimentacion (idAlimentacion, idCliente, tipo_comida, calorias, proteinas_gramos,
                                      carbohidratos_gramos, grasas_gramos, descripcion)
            VALUES (81, 11, 'Almuerzo', 540, 30, 70, 15, 'Recomendación histórica')
            """);
        jdbc.update("""
            INSERT INTO registro_peso (idRegistro, idCliente, fecha, peso, altura)
            VALUES (91, 11, '2026-04-01', 72, 1.75), (92, 11, '2026-04-01', 73, 1.75)
            """);
        jdbc.update("""
            INSERT INTO rutina (idRutina, idCliente, nombre, objetivo, nivel)
            VALUES (61, 11, 'Rutina heredada', 'Movilidad', 'Inicial')
            """);
        jdbc.update("""
            INSERT INTO ejercicio (idEjercicio, nombre, series, repeticiones, descanso_segundos, notas, Rutina_idRutina)
            VALUES (71, 'Sentadilla heredada', 3, 10, 30, 'Mantener la postura', 61)
            """);
        jdbc.update("""
            INSERT INTO plan_suscripcion
            (idPlan, nombre, precio_mensual, duracion_dias, incluye_clases, destacado, activo)
            VALUES (31, 'Plan heredado', 70000, 30, 1, 0, 1)
            """);
        jdbc.update("""
            INSERT INTO suscripcion
            (idSuscripcion, idCliente, idPlan, fecha_inicio, fecha_fin, precio_pagado, estado)
            VALUES (41, 11, 31, '2026-04-01', '2026-05-01', 65000, 'CANCELADA')
            """);
        jdbc.update("""
            INSERT INTO token_recuperacion (idToken, token_hash, tipo_usuario, id_usuario, expira, usado)
            VALUES (51, REPEAT('a', 64), 'CLIENTE', 11, '2026-04-01 15:00:00.123456', 1)
            """);

        Flyway flyway = flyway();
        assertThatThrownBy(flyway::migrate).isInstanceOf(FlywayException.class)
            .hasMessageContaining("non-empty schema");
        flyway.baseline();
        try (var app = iniciarAplicacion()) {
            assertThat(jdbc.queryForList("""
                SELECT CONCAT(version, ':', type) FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank
                """, String.class)).containsExactly("1:BASELINE", "2:SQL", "3:SQL", "4:SQL", "5:SQL", "6:SQL", "7:SQL", "8:SQL", "9:SQL", "10:SQL", "11:SQL", "12:SQL", "13:SQL", "14:SQL", "15:SQL", "16:SQL");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM global_identity", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_membership", Integer.class)).isZero();
            assertThat(columnasClaveInscripciones(jdbc))
                .containsExactly("cliente_idcliente", "clase_idclase");
            assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM rutina r JOIN ejercicio e ON e.Rutina_idRutina = r.idRutina
                WHERE r.idRutina = 61 AND r.idCliente = 11 AND e.idEjercicio = 71
                  AND r.tenant_id IS NULL AND e.tenant_id IS NULL AND e.orden IS NULL AND e.notas = 'Mantener la postura'
                """, Integer.class)).isOne();

            assertThat(jdbc.queryForObject("""
                SELECT descripcion FROM alimentacion WHERE idAlimentacion = 81 AND tenant_id IS NULL
                """, String.class)).isEqualTo("Recomendación histórica");
            assertThat(jdbc.queryForList("""
                SELECT peso FROM registro_peso WHERE idCliente = 11 AND tenant_id IS NULL ORDER BY idRegistro
                """, Double.class)).containsExactly(72d, 73d);

            Cliente cliente = app.getBean(ClienteRepository.class).findByIdWithClases(11).orElseThrow();
            assertThat(cliente.getNombre()).isEqualTo("María");
            assertThat(cliente.getClases()).singleElement().satisfies(clase -> {
                assertThat(clase.getIdClase()).isEqualTo(21);
                assertThat(clase.getDiaSemana()).isEqualTo(DayOfWeek.MONDAY);
                assertThat(clase.getHora().withNano(0)).isEqualTo(LocalTime.of(7, 30));
            });
            assertThat(jdbc.queryForObject(
                "SELECT TIME_FORMAT(hora, '%H:%i:%s.%f') FROM clase WHERE idClase = 21", String.class))
                .isEqualTo("07:30:00.123456");
            Suscripcion suscripcion = app.getBean(SuscripcionRepository.class).findById(41).orElseThrow();
            assertThat(suscripcion.getEstado()).isEqualTo(Suscripcion.Estado.CANCELADA);
            assertThat(suscripcion.getPrecioPagado()).isEqualTo(65000);
            TokenRecuperacion token = app.getBean(TokenRecuperacionRepository.class).findById(51).orElseThrow();
            assertThat(token.getTipoUsuario()).isEqualTo(TokenRecuperacion.TipoUsuario.CLIENTE);
            assertThat(token.getExpira().getNano()).isEqualTo(123_456_000);
            assertThatThrownBy(() -> jdbc.update("INSERT INTO cliente_has_clase (Cliente_idCliente, Clase_idClase) VALUES (11, 21)"))
                .isInstanceOf(DuplicateKeyException.class);
            assertThatThrownBy(() -> jdbc.update("INSERT INTO cliente_has_clase (Cliente_idCliente, Clase_idClase) VALUES (999, 21)"))
                .isInstanceOf(DataIntegrityViolationException.class);
        }

        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cliente_has_clase", Integer.class)).isOne();
    }

    @Test
    void detieneLaMigracionSiEncuentraInscripcionesDuplicadasSinBorrarFilas() {
        cargarEsquemaHeredado();
        JdbcTemplate jdbc = jdbc();
        insertarInscripcionHeredada(jdbc);
        jdbc.update("INSERT INTO cliente_has_clase (Cliente_idCliente, Clase_idClase) VALUES (11, 21)");

        Flyway flyway = flyway();
        flyway.baseline();
        assertThatThrownBy(flyway::migrate).isInstanceOf(FlywayException.class)
            .hasMessageContaining("Duplicate entry");
        assertThat(columnasClaveInscripciones(jdbc)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cliente_has_clase", Integer.class)).isEqualTo(2);
    }

    private ConfigurableApplicationContext iniciarAplicacion() {
        return new SpringApplicationBuilder(FitproApplication.class)
            .profiles("prod")
            .run("--server.port=0",
                "--spring.config.import=optional:classpath:/mysql-it-inexistente.properties",
                "--spring.datasource.url=" + mysql.getJdbcUrl(),
                "--spring.datasource.username=" + mysql.getUsername(),
                "--spring.datasource.password=" + mysql.getPassword(),
                "--spring.flyway.enabled=true");
    }

    private Flyway flyway() {
        return Flyway.configure()
            .dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
            .baselineVersion(MigrationVersion.fromVersion("1"))
            .baselineOnMigrate(false)
            .load();
    }

    private DriverManagerDataSource dataSource() {
        return new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource());
    }

    private void cargarEsquemaHeredado() {
        new ResourceDatabasePopulator(new FileSystemResource("database/fitpro_db.sql"))
            .execute(dataSource());
    }

    private static List<String> columnasClaveInscripciones(JdbcTemplate jdbc) {
        return jdbc.queryForList("""
            SELECT LOWER(COLUMN_NAME) FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cliente_has_clase' AND INDEX_NAME = 'PRIMARY'
            ORDER BY SEQ_IN_INDEX
            """, String.class);
    }

    private static void insertarInscripcionHeredada(JdbcTemplate jdbc) {
        jdbc.update("INSERT INTO cliente (idCliente, nombre, apellido) VALUES (11, 'María', 'Prueba')");
        jdbc.update("""
            INSERT INTO clase (idClase, nombre, dia_semana, hora)
            VALUES (21, 'Clase heredada', 'MONDAY', '07:30:00.123456')
            """);
        jdbc.update("INSERT INTO cliente_has_clase (Cliente_idCliente, Clase_idClase) VALUES (11, 21)");
    }
}
