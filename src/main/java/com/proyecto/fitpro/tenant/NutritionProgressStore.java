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
import java.time.LocalDateTime;
import java.util.Objects;

import static com.proyecto.fitpro.tenant.NutritionProgressDtos.*;
import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;

@Repository
class NutritionProgressStore {

    record Recipient(long id, TenantMembership.Role role) {}

    private static final String FOOD = """
        FROM alimentacion
        WHERE tenant_id = :tenant AND (:client IS NULL OR idCliente = :client)
        """;
    private static final String FOOD_FIELDS = """
        SELECT idAlimentacion, idCliente, tipo_comida, calorias, proteinas_gramos, carbohidratos_gramos,
               grasas_gramos, descripcion
        """;
    private static final String WEIGHTS = " FROM registro_peso WHERE tenant_id = :tenant AND idCliente = :client ";
    private static final String MEASUREMENTS = """
        SELECT fecha, peso, altura, ROUND(peso / (altura * altura), 2) AS imc,
               ROUND(peso - LAG(peso) OVER (ORDER BY fecha), 2) AS cambio
        """ + WEIGHTS;
    private static final String ACCESS = """
        FROM tenant_progress_access a JOIN global_identity i ON i.id = a.recipient_identity_id
        WHERE a.tenant_id = :tenant AND a.client_id = :client AND a.revoked_at IS NULL
          AND a.expires_at > UTC_TIMESTAMP(6)
        """;
    private static final String ACCESS_FIELDS = "SELECT a.id, i.email, a.purpose, a.expires_at ";
    private static final RowMapper<Recommendation> RECOMMENDATION = (rs, row) -> new Recommendation(rs.getInt(1),
        rs.getInt(2), rs.getString(3), rs.getInt(4), rs.getBigDecimal(5), rs.getBigDecimal(6),
        rs.getBigDecimal(7), rs.getString(8));
    private static final RowMapper<Measurement> MEASUREMENT = (rs, row) -> new Measurement(
        rs.getObject(1, LocalDate.class), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5));
    private static final RowMapper<GrantedAccess> GRANT = (rs, row) -> new GrantedAccess(
        rs.getLong(1), rs.getString(2), Purpose.valueOf(rs.getString(3)), rs.getObject(4, LocalDateTime.class));

    private final NamedParameterJdbcTemplate jdbc;

    NutritionProgressStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    ResultPage<Recommendation> recommendations(long tenant, Integer client, int page, int size) {
        return page(FOOD_FIELDS + FOOD, FOOD, " ORDER BY idAlimentacion ", RECOMMENDATION,
            forClient(tenant, client), page, size);
    }

    Recommendation recommendation(long tenant, int id, Integer client) {
        return jdbc.query(FOOD_FIELDS + FOOD + " AND idAlimentacion = :id",
            forClient(tenant, client).addValue("id", id), RECOMMENDATION).stream().findFirst()
            .orElseThrow(NutritionProgressStore::notFound);
    }

    int createRecommendation(long tenant, int client, RecommendationDetails input) {
        var key = new GeneratedKeyHolder();
        jdbc.update("""
            INSERT INTO alimentacion (tenant_id, idCliente, tipo_comida, calorias, proteinas_gramos,
                                      carbohidratos_gramos, grasas_gramos, descripcion)
            VALUES (:tenant, :client, :tipo, :calorias, :proteinas, :carbohidratos, :grasas, :descripcion)
            """, recommendationData(tenant, input).addValue("client", client), key, new String[]{"idAlimentacion"});
        return Objects.requireNonNull(key.getKey()).intValue();
    }

    void updateRecommendation(long tenant, int id, RecommendationDetails input) {
        jdbc.update("""
            UPDATE alimentacion SET tipo_comida = :tipo, calorias = :calorias, proteinas_gramos = :proteinas,
                   carbohidratos_gramos = :carbohidratos, grasas_gramos = :grasas, descripcion = :descripcion
            WHERE tenant_id = :tenant AND idAlimentacion = :id
            """, recommendationData(tenant, input).addValue("id", id));
    }

    void deleteRecommendation(long tenant, int id) {
        int rows = jdbc.update("DELETE FROM alimentacion WHERE tenant_id = :tenant AND idAlimentacion = :id",
            scope(tenant).addValue("id", id));
        if (rows == 0) {
            throw notFound();
        }
    }

    ResultPage<Measurement> measurements(long tenant, int client, int page, int size) {
        return page(MEASUREMENTS, WEIGHTS, " ORDER BY fecha DESC ", MEASUREMENT, forClient(tenant, client), page, size);
    }

    Measurement upsertMeasurement(long tenant, int client, LocalDate date, MeasurementDetails input) {
        var params = forClient(tenant, client).addValue("date", date)
            .addValue("peso", input.pesoKg()).addValue("altura", input.estaturaMetros());
        jdbc.update("""
            INSERT INTO registro_peso (tenant_id, idCliente, fecha, peso, altura)
            VALUES (:tenant, :client, :date, :peso, :altura)
            ON DUPLICATE KEY UPDATE peso = :peso, altura = :altura
            """, params);
        return Objects.requireNonNull(jdbc.queryForObject(
            "SELECT fecha, peso, altura, imc, cambio FROM (" + MEASUREMENTS + ") m WHERE fecha = :date",
            params, MEASUREMENT));
    }

    Recipient lockRecipient(long tenant, String email) {
        return jdbc.query("""
            SELECT i.id, m.role FROM global_identity i
            JOIN tenant_membership m ON m.identity_id = i.id AND m.tenant_id = :tenant
            WHERE i.email = :email AND i.status = 'ACTIVE' AND m.status = 'ACTIVE'
            FOR SHARE
            """, scope(tenant).addValue("email", GlobalIdentity.normalizeEmail(email)),
            (rs, row) -> new Recipient(rs.getLong(1), TenantMembership.Role.valueOf(rs.getString(2))))
            .stream().findFirst().orElseThrow(NutritionProgressStore::notFound);
    }

    ResultPage<GrantedAccess> grants(long tenant, int client, int page, int size) {
        return page(ACCESS_FIELDS + ACCESS, ACCESS, " ORDER BY a.id ", GRANT, forClient(tenant, client), page, size);
    }

    GrantedAccess grant(long tenant, int client, long recipient, Purpose purpose, int days) {
        var params = forClient(tenant, client).addValue("recipient", recipient)
            .addValue("purpose", purpose.name()).addValue("days", days);
        jdbc.update("""
            INSERT INTO tenant_progress_access (tenant_id, client_id, recipient_identity_id, purpose, expires_at)
            VALUES (:tenant, :client, :recipient, :purpose, DATE_ADD(UTC_TIMESTAMP(6), INTERVAL :days DAY))
            ON DUPLICATE KEY UPDATE purpose = :purpose, expires_at = DATE_ADD(UTC_TIMESTAMP(6), INTERVAL :days DAY),
                                    revoked_at = NULL
            """, params);
        return Objects.requireNonNull(jdbc.queryForObject(
            ACCESS_FIELDS + ACCESS + " AND a.recipient_identity_id = :recipient", params, GRANT));
    }

    void revoke(long tenant, int client, long id) {
        int rows = jdbc.update("""
            UPDATE tenant_progress_access SET revoked_at = UTC_TIMESTAMP(6)
            WHERE tenant_id = :tenant AND client_id = :client AND id = :id AND revoked_at IS NULL
            """, forClient(tenant, client).addValue("id", id));
        if (rows == 0) {
            throw notFound();
        }
    }

    boolean hasGrant(long tenant, int client, long identity, Purpose purpose) {
        return !jdbc.queryForList("""
            SELECT a.id FROM tenant_progress_access a
            JOIN cliente c ON c.tenant_id = a.tenant_id AND c.idCliente = a.client_id
            JOIN tenant_membership m ON m.tenant_id = c.tenant_id AND m.identity_id = c.global_identity_id
            JOIN global_identity i ON i.id = m.identity_id
            WHERE a.tenant_id = :tenant AND a.client_id = :client AND a.recipient_identity_id = :recipient
              AND a.purpose = :purpose AND a.revoked_at IS NULL AND a.expires_at > UTC_TIMESTAMP(6)
              AND m.status = 'ACTIVE' AND m.role = 'MEMBER' AND i.status = 'ACTIVE'
            FOR SHARE
            """, forClient(tenant, client).addValue("recipient", identity).addValue("purpose", purpose.name()),
            Long.class).isEmpty();
    }

    private <T> ResultPage<T> page(String query, String from, String order, RowMapper<T> mapper,
                                   MapSqlParameterSource params, int page, int size) {
        params.addValue("limit", size).addValue("offset", (long) page * size);
        long total = Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) " + from, params, Long.class));
        var items = jdbc.query(query + order + " LIMIT :limit OFFSET :offset", params, mapper);
        return new ResultPage<>(items, page, size, total);
    }

    private static MapSqlParameterSource recommendationData(long tenant, RecommendationDetails input) {
        return scope(tenant).addValue("tipo", input.tipoComida().strip()).addValue("calorias", input.calorias())
            .addValue("proteinas", input.proteinasGramos()).addValue("carbohidratos", input.carbohidratosGramos())
            .addValue("grasas", input.grasasGramos()).addValue("descripcion", input.descripcion());
    }

    private static MapSqlParameterSource forClient(long tenant, Integer client) {
        return scope(tenant).addValue("client", client, Types.INTEGER);
    }

    private static MapSqlParameterSource scope(long tenant) {
        return new MapSqlParameterSource("tenant", tenant);
    }

    static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "El recurso no existe en este ámbito");
    }
}
