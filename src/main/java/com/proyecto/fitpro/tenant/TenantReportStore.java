package com.proyecto.fitpro.tenant;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.ReportDtos.*;

@Repository
class TenantReportStore {

    private static final String VIGENCIA = """
        s.estado = 'ACTIVA' AND s.fecha_inicio <= :today AND s.fecha_fin > :today
        """;
    private static final String PLAN_STATS = """
        FROM plan_suscripcion p LEFT JOIN (
            SELECT s.idPlan, COUNT(*) AS vigentes
            FROM suscripcion s WHERE s.tenant_id = :tenant AND
        """ + VIGENCIA + """
            GROUP BY s.idPlan
        ) totals ON totals.idPlan = p.idPlan
        WHERE p.tenant_id = :tenant
        """;
    private static final String CLASS_STATS = """
        FROM clase c LEFT JOIN (
            SELECT Clase_idClase, COUNT(*) AS inscritos
            FROM cliente_has_clase WHERE tenant_id = :tenant GROUP BY Clase_idClase
        ) totals ON totals.Clase_idClase = c.idClase
        WHERE c.tenant_id = :tenant
        """;

    private final NamedParameterJdbcTemplate jdbc;

    TenantReportStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Dashboard dashboard(long tenant, LocalDate today, String zone, Period period) {
        return Objects.requireNonNull(jdbc.queryForObject("""
            SELECT
              (SELECT COUNT(*) FROM cliente c
                JOIN tenant_membership m ON m.tenant_id = c.tenant_id AND m.identity_id = c.global_identity_id
                JOIN global_identity i ON i.id = m.identity_id
                WHERE c.tenant_id = :tenant AND m.role = 'MEMBER' AND m.status = 'ACTIVE' AND i.status = 'ACTIVE') AS socios,
              (SELECT COUNT(*) FROM entrenador e
                JOIN tenant_membership m ON m.tenant_id = e.tenant_id AND m.identity_id = e.global_identity_id
                JOIN global_identity i ON i.id = m.identity_id
                WHERE e.tenant_id = :tenant AND m.role = 'TRAINER' AND m.status = 'ACTIVE' AND i.status = 'ACTIVE') AS entrenadores,
              (SELECT COUNT(*) FROM suscripcion s WHERE s.tenant_id = :tenant AND
            """ + VIGENCIA + """
              ) AS vigentes,
              (SELECT COUNT(*) FROM suscripcion s WHERE s.tenant_id = :tenant AND
            """ + VIGENCIA + """
                AND s.fecha_fin <= :noticeUntil) AS vencimientos,
              (SELECT COUNT(*) FROM clase WHERE tenant_id = :tenant) AS clases,
              (SELECT COUNT(*) FROM cliente_has_clase WHERE tenant_id = :tenant) AS inscritos,
              (SELECT COALESCE(SUM(capacidad),0) FROM clase WHERE tenant_id = :tenant) AS capacidad,
              (SELECT COALESCE(SUM(importe_contratado),0) FROM suscripcion
                WHERE tenant_id = :tenant AND fecha_inicio >= :from AND fecha_inicio < :until) AS importe
            """, scope(tenant).addValue("today", today).addValue("noticeUntil", today.plusDays(EXPIRY_NOTICE_DAYS))
                .addValue("from", period.desde()).addValue("until", period.hastaExclusivo()), (rs, row) ->
            new Dashboard(today, zone, period, rs.getLong("socios"), rs.getLong("entrenadores"), rs.getLong("vigentes"),
                rs.getLong("vencimientos"), rs.getLong("clases"), rs.getLong("inscritos"), rs.getLong("capacidad"),
                percentage(rs.getLong("inscritos"), rs.getLong("capacidad")), rs.getBigDecimal("importe"))));
    }

    List<MonthlyGrowth> growth(long tenant, Period period) {
        return jdbc.query("""
            SELECT DATE_FORMAT(fecha_registro, '%Y-%m') AS mes, COUNT(*) AS socios
            FROM cliente
            WHERE tenant_id = :tenant AND fecha_registro >= :from AND fecha_registro < :until
            GROUP BY mes ORDER BY mes
            """, scope(tenant).addValue("from", period.desde()).addValue("until", period.hastaExclusivo()),
            (rs, row) -> new MonthlyGrowth(rs.getString(1), rs.getLong(2)));
    }

    ResultPage<PlanStats> plans(long tenant, LocalDate today, int page, int size) {
        return page("SELECT p.idPlan, p.nombre, p.activo, COALESCE(totals.vigentes,0) " + PLAN_STATS + " ORDER BY p.idPlan ",
            "SELECT COUNT(*) FROM plan_suscripcion WHERE tenant_id = :tenant",
            scope(tenant).addValue("today", today), page, size,
            (rs, row) -> new PlanStats(rs.getInt(1), rs.getString(2), rs.getBoolean(3), rs.getLong(4)));
    }

    ResultPage<ClassStats> classes(long tenant, int page, int size) {
        return page("""
            SELECT c.idClase, c.nombre, c.dia_semana, TIME_FORMAT(c.hora,'%H:%i'), c.capacidad,
              COALESCE(totals.inscritos,0)
            """ + CLASS_STATS + " ORDER BY c.idClase ",
            "SELECT COUNT(*) FROM clase WHERE tenant_id = :tenant", scope(tenant), page, size,
            (rs, row) -> new ClassStats(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getInt(5), rs.getLong(6), percentage(rs.getLong(6), rs.getInt(5))));
    }

    private <T> ResultPage<T> page(String query, String count, MapSqlParameterSource params, int page, int size,
                                   RowMapper<T> mapper) {
        params.addValue("limit", size).addValue("offset", (long) page * size);
        long total = Objects.requireNonNull(jdbc.queryForObject(count, params, Long.class));
        var items = jdbc.query(query + " LIMIT :limit OFFSET :offset", params, mapper);
        return new ResultPage<>(items, page, size, total);
    }

    private static BigDecimal percentage(long used, long total) {
        return total == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(used).scaleByPowerOfTen(2)
            .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    private static MapSqlParameterSource scope(long tenant) {
        return new MapSqlParameterSource("tenant", tenant);
    }
}
