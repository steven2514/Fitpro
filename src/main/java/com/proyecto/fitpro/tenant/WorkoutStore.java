package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Types;
import java.util.Objects;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.OperationalProfileDtos.StudentSummary;
import static com.proyecto.fitpro.tenant.WorkoutDtos.*;

@Repository
class WorkoutStore {

    record Viewer(Integer client, Integer trainer) {}

    private static final String STUDENTS = """
        FROM cliente_has_clase n
        JOIN clase c ON c.tenant_id = n.tenant_id AND c.idClase = n.Clase_idClase
        JOIN cliente p ON p.tenant_id = n.tenant_id AND p.idCliente = n.Cliente_idCliente
        JOIN tenant_membership m ON m.tenant_id = p.tenant_id AND m.identity_id = p.global_identity_id
        JOIN global_identity i ON i.id = m.identity_id
        WHERE n.tenant_id = :tenant AND c.Entrenador_idEntrenador = :trainer
          AND m.role = 'MEMBER' AND m.status = 'ACTIVE' AND i.status = 'ACTIVE'
        """;
    private static final String WORKOUT_FIELDS = """
        SELECT r.idRutina, r.idCliente, r.Entrenador_idEntrenador, r.nombre, r.objetivo, r.nivel,
          (SELECT CONCAT_WS(' ', p.nombre, p.apellido) FROM cliente p
           WHERE p.tenant_id = r.tenant_id AND p.idCliente = r.idCliente),
          (SELECT e.nombre FROM entrenador e
           WHERE e.tenant_id = r.tenant_id AND e.idEntrenador = r.Entrenador_idEntrenador)
        """;
    private static final String WORKOUTS = " FROM rutina r WHERE r.tenant_id = :tenant ";
    private static final String EXERCISE_FIELDS = """
        SELECT e.idEjercicio, e.Rutina_idRutina, e.nombre, e.series, e.repeticiones, e.descanso_segundos, e.notas,
               e.grupo_muscular, e.descripcion, e.orden
        """;
    private static final String EXERCISES = """
        FROM ejercicio e WHERE e.tenant_id = :tenant AND e.Rutina_idRutina = :workout
        """;

    private static final RowMapper<Workout> WORKOUT = (rs, row) -> new Workout(
        rs.getInt(1), rs.getInt(2), rs.getObject(3, Integer.class), rs.getString(4), rs.getString(5), rs.getString(6),
        rs.getString(7), rs.getString(8)
    );
    private static final RowMapper<Exercise> EXERCISE = (rs, row) -> new Exercise(
        rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getInt(4), rs.getInt(5), rs.getInt(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getObject(10, Integer.class)
    );

    private final NamedParameterJdbcTemplate jdbc;

    WorkoutStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    int ownTrainer(long tenant, long identity) {
        return jdbc.queryForList("""
            SELECT idEntrenador FROM entrenador WHERE tenant_id = :tenant AND global_identity_id = :identity
            """, scope(tenant).addValue("identity", identity), Integer.class)
            .stream().findFirst().orElseThrow(WorkoutStore::notFound);
    }

    void requireStudent(long tenant, int trainer, int client) {
        boolean present = !jdbc.queryForList("SELECT n.Cliente_idCliente " + STUDENTS + " AND n.Cliente_idCliente = :client LIMIT 1 FOR SHARE",
            scope(tenant).addValue("trainer", trainer).addValue("client", client), Integer.class).isEmpty();
        if (!present) {
            throw notFound();
        }
    }

    ResultPage<StudentSummary> students(long tenant, int trainer, int page, int size) {
        String from = " FROM (SELECT DISTINCT p.idCliente, p.nombre, p.apellido " + STUDENTS + ") eligible ";
        return page("SELECT idCliente, nombre, apellido ", from, " ORDER BY idCliente ",
            (rs, row) -> new StudentSummary(rs.getInt(1), rs.getString(2), rs.getString(3)),
            scope(tenant).addValue("trainer", trainer), page, size);
    }

    long studentCount(long tenant, int trainer) {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(DISTINCT p.idCliente) " + STUDENTS,
            scope(tenant).addValue("trainer", trainer), Long.class));
    }

    long trainerWorkoutCount(long tenant, int trainer) {
        var viewer = new Viewer(null, trainer);
        return Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) " + visibleWorkouts(viewer),
            workoutViewer(tenant, viewer), Long.class));
    }

    ResultPage<Workout> workouts(long tenant, Viewer viewer, Integer clientFilter, Integer trainerFilter, String query, String level, int page, int size) {
        var params = workoutViewer(tenant, viewer).addValue("filter", clientFilter, Types.INTEGER)
            .addValue("trainerFilter", trainerFilter, Types.INTEGER);
        String from = visibleWorkouts(viewer)
            + " AND (:filter IS NULL OR r.idCliente = :filter)"
            + " AND (:trainerFilter IS NULL OR r.Entrenador_idEntrenador = :trainerFilter)";
        if (!query.isEmpty()) {
            from += " AND LOCATE(LOWER(:q), LOWER(CONCAT_WS(' ', r.nombre, r.objetivo))) > 0";
            params.addValue("q", query);
        }
        if (!level.isEmpty()) {
            from += " AND r.nivel = :level";
            params.addValue("level", level);
        }
        return page(WORKOUT_FIELDS, from,
            " ORDER BY r.idRutina DESC ", WORKOUT, params, page, size);
    }

    Workout workout(long tenant, int id, Viewer viewer) {
        return jdbc.query(WORKOUT_FIELDS + visibleWorkouts(viewer) + " AND r.idRutina = :id",
            workoutViewer(tenant, viewer).addValue("id", id), WORKOUT).stream().findFirst()
            .orElseThrow(WorkoutStore::notFound);
    }

    Workout lockWorkout(long tenant, int id) {
        return jdbc.query(WORKOUT_FIELDS + WORKOUTS + " AND r.idRutina = :id FOR UPDATE",
            scope(tenant).addValue("id", id), WORKOUT).stream().findFirst().orElseThrow(WorkoutStore::notFound);
    }

    int createWorkout(long tenant, int client, Integer trainer, WorkoutDetails details) {
        return insert("""
            INSERT INTO rutina (tenant_id, idCliente, Entrenador_idEntrenador, nombre, objetivo, nivel)
            VALUES (:tenant, :client, :trainer, :nombre, :objetivo, :nivel)
            """, workoutDetails(tenant, details).addValue("client", client).addValue("trainer", trainer, Types.INTEGER),
            "idRutina");
    }

    void updateWorkout(long tenant, int id, WorkoutDetails details) {
        jdbc.update("""
            UPDATE rutina SET nombre = :nombre, objetivo = :objetivo, nivel = :nivel
            WHERE tenant_id = :tenant AND idRutina = :id
            """, workoutDetails(tenant, details).addValue("id", id));
    }

    void deleteWorkout(long tenant, int id) {
        jdbc.update("DELETE FROM ejercicio WHERE tenant_id = :tenant AND Rutina_idRutina = :workout",
            workoutKey(tenant, id));
        jdbc.update("DELETE FROM rutina WHERE tenant_id = :tenant AND idRutina = :workout", workoutKey(tenant, id));
    }

    ResultPage<Exercise> exercises(long tenant, int workout, int page, int size) {
        return page(EXERCISE_FIELDS, EXERCISES, " ORDER BY e.orden IS NULL, e.orden, e.idEjercicio ", EXERCISE, workoutKey(tenant, workout),
            page, size);
    }

    Exercise exercise(long tenant, int workout, int id) {
        return jdbc.query(EXERCISE_FIELDS + EXERCISES + " AND e.idEjercicio = :id",
            workoutKey(tenant, workout).addValue("id", id), EXERCISE).stream().findFirst().orElseThrow(WorkoutStore::notFound);
    }

    int addExercise(long tenant, int workout, ExerciseDetails details) {
        return insert("""
            INSERT INTO ejercicio (tenant_id, Rutina_idRutina, nombre, series, repeticiones, descanso_segundos, notas,
                                    grupo_muscular, descripcion, orden)
            VALUES (:tenant, :workout, :nombre, :series, :repeticiones, :descanso, :notas, :grupo, :descripcion, :orden)
            """, exerciseDetails(tenant, workout, details), "idEjercicio");
    }

    void updateExercise(long tenant, int workout, int id, ExerciseDetails details) {
        jdbc.update("""
            UPDATE ejercicio SET nombre = :nombre, series = :series, repeticiones = :repeticiones,
                                 descanso_segundos = :descanso, notas = :notas,
                                 grupo_muscular = :grupo, descripcion = :descripcion, orden = :orden
            WHERE tenant_id = :tenant AND Rutina_idRutina = :workout AND idEjercicio = :id
            """, exerciseDetails(tenant, workout, details).addValue("id", id));
    }

    void deleteExercise(long tenant, int workout, int id) {
        int rows = jdbc.update("""
            DELETE FROM ejercicio WHERE tenant_id = :tenant AND Rutina_idRutina = :workout AND idEjercicio = :id
            """, workoutKey(tenant, workout).addValue("id", id));
        if (rows == 0) {
            throw notFound();
        }
    }

    private static final String CATALOG_FIELDS = "SELECT id, nombre, grupo_muscular, descripcion, instrucciones ";
    private static final String CATALOG = " FROM exercise_catalog WHERE tenant_id = :tenant ";
    private static final RowMapper<CatalogEntry> CATALOG_ROW = (rs, row) ->
        new CatalogEntry(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5));

    ResultPage<CatalogEntry> catalog(long tenant, String query, String group, int page, int size) {
        String from = CATALOG;
        var params = scope(tenant);
        if (!query.isEmpty()) {
            from += " AND LOCATE(LOWER(:q), LOWER(CONCAT_WS(' ', nombre, descripcion, instrucciones))) > 0";
            params.addValue("q", query);
        }
        if (!group.isEmpty()) {
            from += " AND grupo_muscular = :group";
            params.addValue("group", group);
        }
        return page(CATALOG_FIELDS, from, " ORDER BY nombre, id ", CATALOG_ROW, params, page, size);
    }

    CatalogEntry catalogEntry(long tenant, long id) {
        return jdbc.query(CATALOG_FIELDS + CATALOG + " AND id = :id", scope(tenant).addValue("id", id), CATALOG_ROW)
            .stream().findFirst().orElseThrow(WorkoutStore::catalogNotFound);
    }

    long createCatalog(long tenant, CatalogDetails details) {
        var key = new GeneratedKeyHolder();
        jdbc.update("""
            INSERT INTO exercise_catalog (tenant_id, nombre, grupo_muscular, descripcion, instrucciones)
            VALUES (:tenant, :nombre, :grupo, :descripcion, :instrucciones)
            """, catalogParams(tenant, details), key, new String[]{"id"});
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    void updateCatalog(long tenant, long id, CatalogDetails details) {
        jdbc.update("""
            UPDATE exercise_catalog SET nombre = :nombre, grupo_muscular = :grupo, descripcion = :descripcion,
                                        instrucciones = :instrucciones
            WHERE tenant_id = :tenant AND id = :id
            """, catalogParams(tenant, details).addValue("id", id));
    }

    void deleteCatalog(long tenant, long id) {
        if (jdbc.update("DELETE FROM exercise_catalog WHERE tenant_id = :tenant AND id = :id",
                scope(tenant).addValue("id", id)) == 0) {
            throw catalogNotFound();
        }
    }

    private static MapSqlParameterSource catalogParams(long tenant, CatalogDetails details) {
        return scope(tenant).addValue("nombre", details.nombre().strip()).addValue("grupo", details.grupoMuscular().strip())
            .addValue("descripcion", details.descripcion()).addValue("instrucciones", details.instrucciones());
    }

    private static ResponseStatusException catalogNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "El ejercicio no existe en el catálogo de este gimnasio");
    }

    private static String visibleWorkouts(Viewer viewer) {
        if (viewer.trainer() != null) {
            return WORKOUTS + " AND r.Entrenador_idEntrenador = :trainer AND r.idCliente IN (SELECT n.Cliente_idCliente " + STUDENTS + ")";
        }
        if (viewer.client() != null) {
            return WORKOUTS + " AND r.idCliente = :client ";
        }
        return WORKOUTS;
    }

    private <T> ResultPage<T> page(String fields, String from, String order, RowMapper<T> mapper,
                                   MapSqlParameterSource params, int page, int size) {
        params.addValue("limit", size).addValue("offset", (long) page * size);
        long total = Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) " + from, params, Long.class));
        var rows = jdbc.query(fields + from + order + " LIMIT :limit OFFSET :offset", params, mapper);
        return new ResultPage<>(rows, page, size, total);
    }

    private int insert(String sql, MapSqlParameterSource params, String idColumn) {
        var key = new GeneratedKeyHolder();
        jdbc.update(sql, params, key, new String[]{idColumn});
        return Objects.requireNonNull(key.getKey()).intValue();
    }

    private static MapSqlParameterSource workoutDetails(long tenant, WorkoutDetails details) {
        return scope(tenant).addValue("nombre", details.nombre().strip())
            .addValue("objetivo", details.objetivo()).addValue("nivel", details.nivel());
    }

    private static MapSqlParameterSource exerciseDetails(long tenant, int workout, ExerciseDetails details) {
        return workoutKey(tenant, workout).addValue("nombre", details.nombre().strip())
            .addValue("series", details.series()).addValue("repeticiones", details.repeticiones())
            .addValue("descanso", details.descansoSegundos()).addValue("notas", details.instrucciones())
            .addValue("grupo", details.grupoMuscular()).addValue("descripcion", details.descripcion())
            .addValue("orden", details.orden(), Types.INTEGER);
    }

    private static MapSqlParameterSource workoutViewer(long tenant, Viewer viewer) {
        return scope(tenant).addValue("client", viewer.client(), Types.INTEGER)
            .addValue("trainer", viewer.trainer(), Types.INTEGER);
    }

    private static MapSqlParameterSource workoutKey(long tenant, int workout) {
        return scope(tenant).addValue("workout", workout);
    }

    private static MapSqlParameterSource scope(long tenant) {
        return new MapSqlParameterSource("tenant", tenant);
    }

    static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "La rutina o el ejercicio no existe en este ámbito");
    }
}
