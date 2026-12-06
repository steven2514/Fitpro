package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Types;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;

import static com.proyecto.fitpro.tenant.ClassDtos.*;
import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;

@Repository
class TenantClassStore {

    record AssignedTotals(long classes, long enrollments) {}

    private static final String WEEKDAY =
        "FIELD(c.dia_semana,'MONDAY','TUESDAY','WEDNESDAY','THURSDAY','FRIDAY','SATURDAY','SUNDAY')";
    private static final String ASSIGNMENT = " AND c.Entrenador_idEntrenador = :trainerId ";
    private static final String OCCUPIED = """
        (SELECT COUNT(*) FROM cliente_has_clase n WHERE n.tenant_id = c.tenant_id AND n.Clase_idClase = c.idClase)
        """.strip();
    private static final String CLASSES = """
        FROM clase c LEFT JOIN entrenador e ON e.idEntrenador = c.Entrenador_idEntrenador AND e.tenant_id = c.tenant_id
        WHERE c.tenant_id = :tenant AND (:trainer IS NULL OR e.global_identity_id = :trainer)
        """;
    private static final String FIELDS = """
        SELECT c.idClase, c.nombre, c.descripcion, c.capacidad, c.dia_semana, c.hora, c.duracion_minutos,
               e.idEntrenador, e.nombre,
        """ + OCCUPIED + " AS inscritos ";
    private static final String ORDER = """
        ORDER BY FIELD(c.dia_semana,'MONDAY','TUESDAY','WEDNESDAY','THURSDAY','FRIDAY','SATURDAY','SUNDAY'),
                 c.hora, c.idClase
        """;
    private static final String PARTICIPANTS = """
        FROM cliente_has_clase n JOIN cliente p ON p.idCliente = n.Cliente_idCliente AND p.tenant_id = n.tenant_id
        WHERE n.tenant_id = :tenant AND n.Clase_idClase = :id
        """;
    private static final RowMapper<Scheduled> SCHEDULE = (rs, row) -> {
        int enrolled = rs.getInt("inscritos");
        int capacity = rs.getInt(4);
        return new Scheduled(rs.getInt(1), rs.getString(2), rs.getString(3), capacity,
            DayOfWeek.valueOf(rs.getString(5)), rs.getObject(6, LocalTime.class), rs.getInt(7),
            rs.getObject(8, Integer.class), rs.getString(9), enrolled, Math.max(0, capacity - enrolled));
    };

    private final NamedParameterJdbcTemplate jdbc;

    TenantClassStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    ResultPage<Scheduled> list(long tenant, Long trainer, String search, DayOfWeek day, boolean available, int page, int size) {
        var params = viewer(tenant, trainer).addValue("day", day == null ? null : day.name(), Types.VARCHAR);
        String filter = CLASSES + " AND (:day IS NULL OR c.dia_semana = :day) ";
        if (!search.isEmpty()) {
            filter += " AND LOCATE(LOWER(:search), LOWER(CONCAT_WS(' ', c.nombre, c.descripcion, e.nombre))) > 0 ";
            params.addValue("search", search);
        }
        if (available) {
            filter += " AND " + OCCUPIED + " < c.capacidad ";
        }
        return page(filter, FIELDS, ORDER, params, page, size, SCHEDULE);
    }

    ResultPage<Scheduled> assigned(long tenant, int trainerId, int page, int size) {
        var params = viewer(tenant, null).addValue("trainerId", trainerId);
        return page(CLASSES + ASSIGNMENT, FIELDS, ORDER, params, page, size, SCHEDULE);
    }

    AssignedTotals assignedTotals(long tenant, int trainerId) {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*), COALESCE(SUM(" + OCCUPIED + "),0) "
            + CLASSES + ASSIGNMENT, viewer(tenant, null).addValue("trainerId", trainerId),
            (rs, row) -> new AssignedTotals(rs.getLong(1), rs.getLong(2))));
    }

    List<Scheduled> nextAssigned(long tenant, int trainerId, DayOfWeek today, LocalTime time) {
        return nextClasses(ASSIGNMENT, viewer(tenant, null).addValue("trainerId", trainerId), today, time);
    }

    List<Scheduled> nextEnrolled(long tenant, int clientId, DayOfWeek today, LocalTime time) {
        return nextClasses("""
            AND EXISTS (
                SELECT 1 FROM cliente_has_clase n
                WHERE n.tenant_id = c.tenant_id AND n.Clase_idClase = c.idClase AND n.Cliente_idCliente = :clientId
            )
            """, viewer(tenant, null).addValue("clientId", clientId), today, time);
    }

    private List<Scheduled> nextClasses(String condition, MapSqlParameterSource params, DayOfWeek today, LocalTime time) {
        String order = " ORDER BY CASE WHEN " + WEEKDAY + " < :day OR (" + WEEKDAY
            + " = :day AND c.hora < :time) THEN 1 ELSE 0 END, " + WEEKDAY + ", c.hora, c.idClase LIMIT 4";
        return jdbc.query(FIELDS + CLASSES + condition + order, params.addValue("day", today.getValue())
            .addValue("time", time), SCHEDULE);
    }

    Scheduled detail(long tenant, int id, Long trainer) {
        return jdbc.query(FIELDS + CLASSES + " AND c.idClase = :id", viewer(tenant, trainer).addValue("id", id), SCHEDULE)
            .stream().findFirst().orElseThrow(TenantClassStore::classNotFound);
    }

    int lockCapacity(long tenant, int id) {
        return jdbc.queryForList("SELECT capacidad FROM clase WHERE tenant_id = :tenant AND idClase = :id FOR UPDATE",
            classKey(tenant, id), Integer.class).stream().findFirst().orElseThrow(TenantClassStore::classNotFound);
    }

    int create(long tenant, Details details) {
        var key = new GeneratedKeyHolder();
        jdbc.update("""
            INSERT INTO clase (tenant_id, nombre, descripcion, capacidad, dia_semana, hora, duracion_minutos, Entrenador_idEntrenador)
            VALUES (:tenant, :nombre, :descripcion, :capacidad, :dia, :hora, :duracion, :entrenador)
            """, fields(tenant, details), key, new String[]{"idClase"});
        return Objects.requireNonNull(key.getKey()).intValue();
    }

    void update(long tenant, int id, Details details) {
        jdbc.update("""
            UPDATE clase SET nombre = :nombre, descripcion = :descripcion, capacidad = :capacidad,
                             dia_semana = :dia, hora = :hora, duracion_minutos = :duracion,
                             Entrenador_idEntrenador = :entrenador
            WHERE tenant_id = :tenant AND idClase = :id
            """, fields(tenant, details).addValue("id", id));
    }

    void delete(long tenant, int id) {
        jdbc.update("DELETE FROM clase WHERE tenant_id = :tenant AND idClase = :id", classKey(tenant, id));
    }

    void requireAssignableTrainer(long tenant, Integer trainer) {
        if (trainer == null) {
            return;
        }
        boolean found = !jdbc.queryForList("""
            SELECT e.idEntrenador FROM entrenador e
            JOIN tenant_membership m ON m.tenant_id = e.tenant_id AND m.identity_id = e.global_identity_id
            JOIN global_identity i ON i.id = m.identity_id
            WHERE e.tenant_id = :tenant AND e.idEntrenador = :id
              AND m.role = 'TRAINER' AND m.status = 'ACTIVE' AND i.status = 'ACTIVE'
            FOR SHARE
            """, classKey(tenant, trainer), Integer.class).isEmpty();
        if (!found) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe un entrenador activo para este gimnasio");
        }
    }

    int ownClient(long tenant, long identity) {
        return jdbc.queryForList("""
            SELECT idCliente FROM cliente WHERE tenant_id = :tenant AND global_identity_id = :identity
            """, new MapSqlParameterSource("tenant", tenant).addValue("identity", identity), Integer.class)
            .stream().findFirst().orElseThrow(TenantClassStore::clientNotFound);
    }

    void requireEligibleClientProfile(long tenant, int client) {
        boolean found = !jdbc.queryForList("""
            SELECT p.idCliente FROM cliente p
            JOIN tenant_membership m ON m.tenant_id = p.tenant_id AND m.identity_id = p.global_identity_id
            JOIN global_identity i ON i.id = m.identity_id
            WHERE p.tenant_id = :tenant AND p.idCliente = :id
              AND m.role = 'MEMBER' AND m.status = 'ACTIVE' AND i.status = 'ACTIVE'
            FOR SHARE
            """, classKey(tenant, client), Integer.class).isEmpty();
        if (!found) {
            throw clientNotFound();
        }
    }

    int countEnrolled(long tenant, int classId) {
        return Objects.requireNonNull(jdbc.queryForObject("""
            SELECT COUNT(*) FROM cliente_has_clase WHERE tenant_id = :tenant AND Clase_idClase = :id
            """, classKey(tenant, classId), Integer.class));
    }

    boolean isEnrolled(long tenant, int classId, int client) {
        return !jdbc.queryForList("""
            SELECT Cliente_idCliente FROM cliente_has_clase
            WHERE tenant_id = :tenant AND Clase_idClase = :id AND Cliente_idCliente = :client
            """, enrollmentKey(tenant, classId, client), Integer.class).isEmpty();
    }

    void enroll(long tenant, int classId, int client) {
        jdbc.update("""
            INSERT INTO cliente_has_clase (tenant_id, Clase_idClase, Cliente_idCliente)
            VALUES (:tenant, :id, :client)
            """, enrollmentKey(tenant, classId, client));
    }

    void cancel(long tenant, int classId, int client) {
        int deleted = jdbc.update("""
            DELETE FROM cliente_has_clase WHERE tenant_id = :tenant AND Clase_idClase = :id AND Cliente_idCliente = :client
            """, enrollmentKey(tenant, classId, client));
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "La inscripción no existe");
        }
    }

    ResultPage<Participant> participants(long tenant, int id, int page, int size) {
        return page(PARTICIPANTS, "SELECT p.idCliente, p.nombre, p.apellido ", " ORDER BY p.idCliente ",
            classKey(tenant, id), page, size,
            (rs, row) -> new Participant(rs.getInt(1), rs.getString(2), rs.getString(3)));
    }

    private <T> ResultPage<T> page(String from, String fields, String order, MapSqlParameterSource params,
                                   int page, int size, RowMapper<T> mapper) {
        params.addValue("limit", size).addValue("offset", (long) page * size);
        long total = Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) " + from, params, Long.class));
        var rows = jdbc.query(fields + from + order + " LIMIT :limit OFFSET :offset", params, mapper);
        return new ResultPage<>(rows, page, size, total);
    }

    private static MapSqlParameterSource fields(long tenant, Details details) {
        return new MapSqlParameterSource("tenant", tenant).addValue("nombre", details.nombre().strip())
            .addValue("descripcion", details.descripcion()).addValue("capacidad", details.capacidad())
            .addValue("dia", details.diaSemana().name()).addValue("hora", details.hora())
            .addValue("duracion", details.duracionMinutos()).addValue("entrenador", details.entrenadorId(), Types.INTEGER);
    }

    private static MapSqlParameterSource viewer(long tenant, Long trainer) {
        return new MapSqlParameterSource("tenant", tenant).addValue("trainer", trainer, Types.BIGINT);
    }

    private static MapSqlParameterSource classKey(long tenant, int id) {
        return new MapSqlParameterSource("tenant", tenant).addValue("id", id);
    }

    private static MapSqlParameterSource enrollmentKey(long tenant, int id, int client) {
        return classKey(tenant, id).addValue("client", client);
    }

    private static ResponseStatusException classNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "La clase no existe");
    }

    private static ResponseStatusException clientNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe un cliente activo para este gimnasio");
    }
}
