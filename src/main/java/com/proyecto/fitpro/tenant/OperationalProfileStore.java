package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Types;
import java.time.LocalDate;
import java.util.Objects;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.*;

@Repository
class OperationalProfileStore {

    private static final String CLIENT = """
        FROM cliente p JOIN global_identity i ON i.id = p.global_identity_id
        JOIN tenant_membership m ON m.tenant_id = p.tenant_id AND m.identity_id = p.global_identity_id
        WHERE p.tenant_id = :tenant
        """;
    private static final String TRAINER = """
        FROM entrenador p JOIN global_identity i ON i.id = p.global_identity_id
        JOIN tenant_membership m ON m.tenant_id = p.tenant_id AND m.identity_id = p.global_identity_id
        WHERE p.tenant_id = :tenant
        """;
    private static final String CLIENT_FIELDS = """
        SELECT p.idCliente, i.id, i.email, p.nombre, p.apellido, p.documento, p.telefono, p.direccion, p.fecha_registro, m.status
        """;
    private static final String TRAINER_FIELDS = """
        SELECT p.idEntrenador, i.id, i.email, p.nombre, p.especialidad, p.horario, p.telefono, m.status
        """;
    private static final String CLIENT_SUMMARY =
        "SELECT p.idCliente, p.nombre, p.apellido, p.fecha_registro, m.status ";
    private static final String TRAINER_SUMMARY =
        "SELECT p.idEntrenador, p.nombre, p.especialidad, m.status ";

    private static final String CLIENT_SEARCH = """
        AND (LOCATE(LOWER(:q), LOWER(CONCAT_WS(' ', p.nombre, p.apellido, p.documento))) > 0
             OR LOCATE(LOWER(:q), LOWER(i.email)) > 0)
        """;
    private static final String TRAINER_SEARCH = """
        AND (LOCATE(LOWER(:q), LOWER(CONCAT_WS(' ', p.nombre, p.especialidad))) > 0
             OR LOCATE(LOWER(:q), LOWER(i.email)) > 0)
        """;
    private static final String VIEWER = " AND (:viewer IS NULL OR p.global_identity_id = :viewer)";

    private static final RowMapper<ClientProfile> CLIENT_ROW = (rs, index) -> new ClientProfile(
        rs.getInt(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
        rs.getString(7), rs.getString(8), rs.getObject(9, LocalDate.class), TenantMembership.Status.valueOf(rs.getString(10))
    );
    private static final RowMapper<TrainerProfile> TRAINER_ROW = (rs, index) -> new TrainerProfile(
        rs.getInt(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7),
        TenantMembership.Status.valueOf(rs.getString(8))
    );
    private static final RowMapper<ClientSummary> CLIENT_LIST_ROW = (rs, row) -> new ClientSummary(
        rs.getInt(1), rs.getString(2), rs.getString(3), rs.getObject(4, LocalDate.class),
        TenantMembership.Status.valueOf(rs.getString(5)));
    private static final RowMapper<TrainerSummary> TRAINER_LIST_ROW = (rs, row) -> new TrainerSummary(
        rs.getInt(1), rs.getString(2), rs.getString(3), TenantMembership.Status.valueOf(rs.getString(4)));

    private final NamedParameterJdbcTemplate jdbc;

    OperationalProfileStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    ResultPage<ClientSummary> clients(long tenant, String query, TenantMembership.Status status, int page, int size) {
        return page(CLIENT + membershipFilter(status), CLIENT_SUMMARY, CLIENT_SEARCH, "p.idCliente", CLIENT_LIST_ROW,
            membershipParams(tenant, status), query, page, size);
    }

    ResultPage<TrainerSummary> trainers(long tenant, String query, TenantMembership.Status status, int page, int size) {
        return page(TRAINER + membershipFilter(status), TRAINER_SUMMARY, TRAINER_SEARCH, "p.idEntrenador", TRAINER_LIST_ROW,
            membershipParams(tenant, status), query, page, size);
    }

    private static String membershipFilter(TenantMembership.Status status) {
        return status == null ? "" : " AND m.status = :membershipStatus";
    }

    private static MapSqlParameterSource membershipParams(long tenant, TenantMembership.Status status) {
        return new MapSqlParameterSource("tenant", tenant).addValue("membershipStatus", status == null ? null : status.name());
    }

    ClientProfile client(long tenant, int id, Long viewer) {
        return jdbc.query(CLIENT_FIELDS + CLIENT + " AND p.idCliente = :id" + VIEWER, view(tenant, id, viewer), CLIENT_ROW)
            .stream().findFirst().orElseThrow(OperationalProfileStore::notFound);
    }

    ClientProfile ownClient(long tenant, long identity) {
        return jdbc.query(CLIENT_FIELDS + CLIENT + " AND p.global_identity_id = :identity",
            new MapSqlParameterSource("tenant", tenant).addValue("identity", identity), CLIENT_ROW)
            .stream().findFirst().orElseThrow(OperationalProfileStore::notFound);
    }

    TrainerProfile trainer(long tenant, int id, Long viewer) {
        return jdbc.query(TRAINER_FIELDS + TRAINER + " AND p.idEntrenador = :id" + VIEWER, view(tenant, id, viewer), TRAINER_ROW)
            .stream().findFirst().orElseThrow(OperationalProfileStore::notFound);
    }

    int createClient(long tenant, long identity, ClientDetails data, LocalDate registrationDate) {
        return insert("""
            INSERT INTO cliente (tenant_id, global_identity_id, nombre, apellido, documento, telefono, direccion, fecha_registro)
            VALUES (:tenant, :identity, :nombre, :apellido, :documento, :telefono, :direccion, :fecha)
            """, clientData(tenant, data).addValue("identity", identity).addValue("fecha", registrationDate), "idCliente");
    }

    int createTrainer(long tenant, long identity, TrainerDetails data) {
        return insert("""
            INSERT INTO entrenador (tenant_id, global_identity_id, nombre, especialidad, horario, telefono)
            VALUES (:tenant, :identity, :nombre, :especialidad, :horario, :telefono)
            """, trainerData(tenant, data).addValue("identity", identity), "idEntrenador");
    }

    void updateClient(long tenant, int id, ClientDetails data) {
        jdbc.update("""
            UPDATE cliente SET nombre = :nombre, apellido = :apellido, documento = :documento,
                               telefono = :telefono, direccion = :direccion
            WHERE tenant_id = :tenant AND idCliente = :id
            """, clientData(tenant, data).addValue("id", id));
    }

    void updateTrainer(long tenant, int id, TrainerDetails data) {
        jdbc.update("""
            UPDATE entrenador SET nombre = :nombre, especialidad = :especialidad, horario = :horario, telefono = :telefono
            WHERE tenant_id = :tenant AND idEntrenador = :id
            """, trainerData(tenant, data).addValue("id", id));
    }

    void deleteClient(long tenant, int id) {
        requireDeleted(jdbc.update("DELETE FROM cliente WHERE tenant_id = :tenant AND idCliente = :id", key(tenant, id)));
    }

    void deleteTrainer(long tenant, int id) {
        requireDeleted(jdbc.update("DELETE FROM entrenador WHERE tenant_id = :tenant AND idEntrenador = :id", key(tenant, id)));
    }

    long eligibleIdentity(long tenant, String email, TenantMembership.Role role) {
        return jdbc.queryForList("""
            SELECT m.identity_id FROM tenant_membership m
            JOIN global_identity i ON i.id = m.identity_id
            WHERE m.tenant_id = :tenant AND i.email = :email
              AND m.role = :role AND m.status = 'ACTIVE' AND i.status = 'ACTIVE'
            FOR SHARE
            """, new MapSqlParameterSource("tenant", tenant).addValue("email", GlobalIdentity.normalizeEmail(email))
                .addValue("role", role.name()), Long.class)
            .stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe una membresía activa para ese perfil"));
    }

    private <T> ResultPage<T> page(String from, String fields, String search, String order, RowMapper<T> mapper,
                                   MapSqlParameterSource params, String query, int page, int size) {
        String condition = query.isEmpty() ? from : from + "\n" + search;
        params.addValue("q", query)
            .addValue("limit", size).addValue("offset", (long) page * size);
        long total = Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) " + condition, params, Long.class));
        var items = jdbc.query(fields + condition + " ORDER BY " + order + " LIMIT :limit OFFSET :offset", params, mapper);
        return new ResultPage<>(items, page, size, total);
    }

    private int insert(String sql, MapSqlParameterSource params, String idColumn) {
        var result = new GeneratedKeyHolder();
        jdbc.update(sql, params, result, new String[]{idColumn});
        return Objects.requireNonNull(result.getKey()).intValue();
    }

    private static MapSqlParameterSource clientData(long tenant, ClientDetails data) {
        return new MapSqlParameterSource("tenant", tenant).addValue("nombre", data.nombre().strip())
            .addValue("apellido", data.apellido().strip()).addValue("documento", optional(data.documento()))
            .addValue("telefono", optional(data.telefono())).addValue("direccion", optional(data.direccion()));
    }

    private static MapSqlParameterSource trainerData(long tenant, TrainerDetails data) {
        return new MapSqlParameterSource("tenant", tenant).addValue("nombre", data.nombre().strip())
            .addValue("especialidad", optional(data.especialidad())).addValue("horario", optional(data.horario()))
            .addValue("telefono", optional(data.telefono()));
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static MapSqlParameterSource key(long tenant, int id) {
        return new MapSqlParameterSource("tenant", tenant).addValue("id", id);
    }

    private static MapSqlParameterSource view(long tenant, int id, Long viewer) {
        return key(tenant, id).addValue("viewer", viewer, Types.BIGINT);
    }

    private static void requireDeleted(int rows) {
        if (rows == 0) {
            throw notFound();
        }
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "El perfil no existe");
    }
}
