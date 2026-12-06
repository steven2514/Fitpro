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
import java.util.Optional;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.PlanSubscriptionDtos.*;

@Repository
class PlanSubscriptionStore {

    private static final String PLAN_FIELDS = """
        SELECT idPlan, nombre, descripcion, precio_mensual, duracion_dias, beneficios, incluye_clases, destacado, activo
        """;
    private static final String PLANS = " FROM plan_suscripcion WHERE tenant_id = :tenant ";
    private static final String CURRENT = "s.estado = 'ACTIVA' AND s.fecha_inicio <= :today AND s.fecha_fin > :today";
    private static final String NEAR_EXPIRY = CURRENT + " AND s.fecha_fin <= :noticeUntil";

    private static final String SUBSCRIPTION_FIELDS = """
        SELECT s.idSuscripcion, s.idCliente, s.idPlan, p.nombre, s.fecha_inicio, s.fecha_fin,
               CASE WHEN s.estado = 'ACTIVA' AND s.fecha_fin <= :today THEN 'VENCIDA' ELSE s.estado END,
               s.importe_contratado, s.incluye_clases_contratado, CONCAT_WS(' ', c.nombre, c.apellido),
        """ + CURRENT + ", " + NEAR_EXPIRY + ", s.beneficios_contratados, s.beneficios_registrados ";
    private static final String SUBSCRIPTIONS = """
        FROM suscripcion s JOIN plan_suscripcion p ON p.idPlan = s.idPlan AND p.tenant_id = s.tenant_id
        JOIN cliente c ON c.idCliente = s.idCliente AND c.tenant_id = s.tenant_id
        WHERE s.tenant_id = :tenant AND (:client IS NULL OR s.idCliente = :client)
        """;
    private static final String CURRENCY = "COP";
    private static final RowMapper<PlanView> PLAN_ROW = (rs, row) -> new PlanView(rs.getInt(1), rs.getString(2),
        rs.getString(3), rs.getInt(4), rs.getInt(5), rs.getString(6), rs.getBoolean(7), rs.getBoolean(8),
        rs.getBoolean(9), CURRENCY);
    private static final RowMapper<SubscriptionView> SUBSCRIPTION_ROW = (rs, row) -> new SubscriptionView(rs.getInt(1),
        rs.getInt(2), rs.getInt(3), rs.getString(4), rs.getObject(5, LocalDate.class), rs.getObject(6, LocalDate.class),
        Status.valueOf(rs.getString(7)), rs.getLong(8), rs.getBoolean(9), CURRENCY,
        rs.getString(10), rs.getBoolean(11), rs.getBoolean(12), rs.getString(13), rs.getBoolean(14));

    private final NamedParameterJdbcTemplate jdbc;

    PlanSubscriptionStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    ResultPage<PlanView> plans(long tenant, boolean activeOnly, int page, int size) {
        return page(PLAN_FIELDS, planFilter(activeOnly), " ORDER BY idPlan ", PLAN_ROW, scope(tenant), page, size);
    }

    PlanView plan(long tenant, int id, boolean activeOnly) {
        return jdbc.query(PLAN_FIELDS + planFilter(activeOnly) + " AND idPlan = :id", key(tenant, id), PLAN_ROW)
            .stream().findFirst().orElseThrow(PlanSubscriptionStore::planNotFound);
    }

    PlanView lockAvailablePlan(long tenant, int id) {
        PlanView plan = jdbc.query(PLAN_FIELDS + PLANS + " AND idPlan = :id FOR SHARE", key(tenant, id), PLAN_ROW)
            .stream().findFirst().orElseThrow(PlanSubscriptionStore::planNotFound);
        if (!plan.activo()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El plan ya no está disponible");
        }
        return plan;
    }

    int createPlan(long tenant, PlanDetails input) {
        return insert("""
            INSERT INTO plan_suscripcion
              (tenant_id, nombre, descripcion, precio_mensual, duracion_dias, beneficios, incluye_clases, destacado, activo)
            VALUES (:tenant, :nombre, :descripcion, :precio, :duracion, :beneficios, :clases, :destacado, TRUE)
            """, planData(tenant, input), "idPlan");
    }

    void updatePlan(long tenant, int id, PlanDetails input) {
        jdbc.update("""
            UPDATE plan_suscripcion SET nombre = :nombre, descripcion = :descripcion, precio_mensual = :precio,
              duracion_dias = :duracion, beneficios = :beneficios, incluye_clases = :clases, destacado = :destacado
            WHERE tenant_id = :tenant AND idPlan = :id
            """, planData(tenant, input).addValue("id", id));
    }

    void deactivatePlan(long tenant, int id) {
        jdbc.update("UPDATE plan_suscripcion SET activo = FALSE WHERE tenant_id = :tenant AND idPlan = :id", key(tenant, id));
    }

    ResultPage<SubscriptionView> subscriptions(long tenant, Integer client, LocalDate today, Filters filters, int page, int size) {
        String from = SUBSCRIPTIONS;
        var params = subscriptionScope(tenant, client, today);
        if (filters.currentOnly()) {
            from += " AND " + CURRENT;
        }
        if (filters.status() != null) {
            from += " AND " + switch (filters.status()) {
                case VIGENTE -> CURRENT;
                case PROXIMA -> NEAR_EXPIRY;
                case CANCELADA -> "s.estado = 'CANCELADA'";
                case VENCIDA -> "(s.estado = 'VENCIDA' OR (s.estado = 'ACTIVA' AND s.fecha_fin <= :today))";
            };
        }
        if (filters.planId() != null) {
            from += " AND s.idPlan = :plan";
            params.addValue("plan", filters.planId());
        }
        if (filters.from() != null) {
            from += " AND s.fecha_fin >= :expiryFrom";
            params.addValue("expiryFrom", filters.from());
        }
        if (filters.to() != null) {
            from += " AND s.fecha_fin <= :expiryTo";
            params.addValue("expiryTo", filters.to());
        }
        return page(SUBSCRIPTION_FIELDS, from, " ORDER BY s.idSuscripcion DESC ", SUBSCRIPTION_ROW, params, page, size);
    }

    SubscriptionView subscription(long tenant, int id, Integer client, LocalDate today) {
        return jdbc.query(SUBSCRIPTION_FIELDS + SUBSCRIPTIONS + " AND s.idSuscripcion = :id",
            subscriptionScope(tenant, client, today).addValue("id", id), SUBSCRIPTION_ROW)
            .stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "La suscripción no existe"));
    }

    Optional<SubscriptionView> currentSubscription(long tenant, int client, LocalDate today) {
        return jdbc.query(SUBSCRIPTION_FIELDS + SUBSCRIPTIONS + " AND " + CURRENT + " ORDER BY s.idSuscripcion DESC LIMIT 1",
            subscriptionScope(tenant, client, today), SUBSCRIPTION_ROW).stream().findFirst();
    }

    int ownClient(long tenant, long identity) {
        return jdbc.queryForList("""
            SELECT idCliente FROM cliente WHERE tenant_id = :tenant AND global_identity_id = :identity
            """, scope(tenant).addValue("identity", identity), Integer.class)
            .stream().findFirst().orElseThrow(PlanSubscriptionStore::clientNotFound);
    }

    void lockClient(long tenant, int id, boolean needsActiveMembership) {
        var params = key(tenant, id);
        boolean exists = !jdbc.queryForList("""
            SELECT idCliente FROM cliente WHERE tenant_id = :tenant AND idCliente = :id FOR UPDATE
            """, params, Integer.class).isEmpty();
        if (!exists) {
            throw clientNotFound();
        }
        if (needsActiveMembership && jdbc.queryForList("""
            SELECT m.id FROM cliente c
            JOIN tenant_membership m ON m.tenant_id = c.tenant_id AND m.identity_id = c.global_identity_id
            JOIN global_identity i ON i.id = m.identity_id
            WHERE c.tenant_id = :tenant AND c.idCliente = :id
              AND m.status = 'ACTIVE' AND i.status = 'ACTIVE' AND m.role = 'MEMBER'
            FOR SHARE
            """, params, Long.class).isEmpty()) {
            throw clientNotFound();
        }
    }

    void closeExpired(long tenant, int client, LocalDate today) {
        jdbc.update("""
            UPDATE suscripcion SET estado = 'VENCIDA'
            WHERE tenant_id = :tenant AND idCliente = :client AND estado = 'ACTIVA' AND fecha_fin <= :today
            """, subscriptionScope(tenant, client, today));
    }

    boolean hasActiveSlot(long tenant, int client) {
        return !jdbc.queryForList("""
            SELECT idSuscripcion FROM suscripcion WHERE tenant_id = :tenant AND cliente_activo = :client
            """, scope(tenant).addValue("client", client), Integer.class).isEmpty();
    }

    boolean isMostRecent(long tenant, int client, int id) {
        Integer latest = jdbc.queryForObject("""
            SELECT MAX(idSuscripcion) FROM suscripcion WHERE tenant_id = :tenant AND idCliente = :client
            """, scope(tenant).addValue("client", client), Integer.class);
        return Objects.equals(latest, id);
    }

    int createSubscription(long tenant, int client, PlanView plan, LocalDate start) {
        return insert("""
            INSERT INTO suscripcion (tenant_id, idCliente, idPlan, fecha_inicio, fecha_fin, estado,
                                     importe_contratado, incluye_clases_contratado, beneficios_contratados,
                                     beneficios_registrados)
            VALUES (:tenant, :client, :plan, :start, :end, 'ACTIVA', :amount, :classes, :benefits, TRUE)
            """, scope(tenant).addValue("client", client).addValue("plan", plan.id())
                .addValue("start", start).addValue("end", start.plusDays(plan.duracionDias()))
                .addValue("amount", plan.precioContrato()).addValue("classes", plan.incluyeClases())
                .addValue("benefits", plan.beneficios(), Types.LONGVARCHAR), "idSuscripcion");
    }

    void extend(long tenant, SubscriptionView subscription, PlanView plan) {
        jdbc.update("""
            UPDATE suscripcion SET fecha_fin = :end, importe_contratado = importe_contratado + :amount
            WHERE tenant_id = :tenant AND idSuscripcion = :id AND estado = 'ACTIVA'
            """, key(tenant, subscription.id()).addValue("end", subscription.fechaFin().plusDays(plan.duracionDias()))
                .addValue("amount", plan.precioContrato()));
    }

    void cancel(long tenant, int id) {
        jdbc.update("UPDATE suscripcion SET estado = 'CANCELADA' WHERE tenant_id = :tenant AND idSuscripcion = :id",
            key(tenant, id));
    }

    boolean qualifiesForClasses(long tenant, int client, LocalDate today) {
        return !jdbc.queryForList("""
            SELECT idSuscripcion FROM suscripcion
            WHERE tenant_id = :tenant AND cliente_activo = :client AND fecha_inicio <= :today AND fecha_fin > :today
              AND incluye_clases_contratado = TRUE
            """, subscriptionScope(tenant, client, today), Integer.class).isEmpty();
    }

    private <T> ResultPage<T> page(String fields, String from, String order, RowMapper<T> mapper,
                                   MapSqlParameterSource params, int page, int size) {
        params.addValue("limit", size).addValue("offset", (long) page * size);
        long total = Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) " + from, params, Long.class));
        var rows = jdbc.query(fields + from + order + " LIMIT :limit OFFSET :offset", params, mapper);
        return new ResultPage<>(rows, page, size, total);
    }

    private int insert(String sql, MapSqlParameterSource values, String idColumn) {
        var key = new GeneratedKeyHolder();
        jdbc.update(sql, values, key, new String[]{idColumn});
        return Objects.requireNonNull(key.getKey()).intValue();
    }

    private static String planFilter(boolean activeOnly) {
        return activeOnly ? PLANS + " AND activo = TRUE " : PLANS;
    }

    private static MapSqlParameterSource planData(long tenant, PlanDetails input) {
        return scope(tenant).addValue("nombre", input.nombre().strip()).addValue("descripcion", input.descripcion())
            .addValue("precio", input.precioContrato()).addValue("duracion", input.duracionDias())
            .addValue("beneficios", input.beneficios()).addValue("clases", input.incluyeClases())
            .addValue("destacado", input.destacado());
    }

    private static MapSqlParameterSource subscriptionScope(long tenant, Integer client, LocalDate today) {
        return scope(tenant).addValue("client", client, Types.INTEGER).addValue("today", today)
            .addValue("noticeUntil", today.plusDays(ReportDtos.EXPIRY_NOTICE_DAYS));
    }

    private static MapSqlParameterSource key(long tenant, int id) {
        return scope(tenant).addValue("id", id);
    }

    private static MapSqlParameterSource scope(long tenant) {
        return new MapSqlParameterSource("tenant", tenant);
    }

    private static ResponseStatusException planNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "El plan no existe");
    }

    private static ResponseStatusException clientNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "El cliente no pertenece al gimnasio o no tiene acceso");
    }
}
