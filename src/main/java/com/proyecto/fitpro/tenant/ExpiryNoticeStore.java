package com.proyecto.fitpro.tenant;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static com.proyecto.fitpro.tenant.ReportDtos.EXPIRY_NOTICE_DAYS;

@Repository
class ExpiryNoticeStore {

    record Gym(long id, String zone) {}
    record Delivery(String recipient, String gym, String plan, LocalDate expiry) {}
    record Claim(long id, Optional<Delivery> delivery) {}
    enum Outcome { SENT, UNCONFIRMED }

    private static final String ACTIVE_SUBSCRIPTION = """
        FROM suscripcion s JOIN tenant t ON t.id = s.tenant_id AND t.status = 'ACTIVE'
        JOIN cliente c ON c.tenant_id = s.tenant_id AND c.idCliente = s.idCliente
        JOIN tenant_membership m ON m.tenant_id = c.tenant_id AND m.identity_id = c.global_identity_id
        JOIN global_identity i ON i.id = m.identity_id
        JOIN plan_suscripcion p ON p.tenant_id = s.tenant_id AND p.idPlan = s.idPlan
        WHERE s.tenant_id = :tenant AND s.estado = 'ACTIVA' AND s.fecha_inicio <= :nowDate
          AND s.fecha_fin > :nowDate AND s.fecha_fin <= :noticeUntil
          AND m.status = 'ACTIVE' AND m.role = 'MEMBER' AND i.status = 'ACTIVE'
        """;

    private final NamedParameterJdbcTemplate jdbc;

    ExpiryNoticeStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Gym> activeGyms(long afterId, int batchSize) {
        return jdbc.query("""
            SELECT id, time_zone FROM tenant WHERE id > :after AND status = 'ACTIVE'
            ORDER BY id LIMIT :limit
            """, new MapSqlParameterSource("after", afterId).addValue("limit", batchSize),
            (rs, row) -> new Gym(rs.getLong(1), rs.getString(2)));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void enqueue(long tenant, LocalDate today) {
        jdbc.update("""
            INSERT INTO tenant_expiry_notice (tenant_id, subscription_id, expires_on, created_at)
            SELECT s.tenant_id, s.idSuscripcion, s.fecha_fin, UTC_TIMESTAMP(6)
            """ + ACTIVE_SUBSCRIPTION + """
            ORDER BY s.idSuscripcion
            ON DUPLICATE KEY UPDATE id = tenant_expiry_notice.id
            """, dated(tenant, today));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<Claim> claim(long tenant, LocalDate today) {
        var params = dated(tenant, today);
        var candidates = jdbc.queryForList("""
            SELECT id FROM tenant_expiry_notice
            WHERE tenant_id = :tenant AND status = 'PENDING'
            ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED
            """, params, Long.class);
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        long id = candidates.getFirst();
        params.addValue("id", id);
        Optional<Delivery> delivery = jdbc.query("""
            SELECT i.email, t.name, p.nombre, s.fecha_fin
            """ + ACTIVE_SUBSCRIPTION + """
              AND EXISTS (
                SELECT 1 FROM tenant_expiry_notice n
                WHERE n.tenant_id = s.tenant_id AND n.subscription_id = s.idSuscripcion
                  AND n.expires_on = s.fecha_fin AND n.id = :id
              )
            FOR SHARE
            """, params, (rs, row) -> new Delivery(rs.getString(1), rs.getString(2), rs.getString(3),
                rs.getObject(4, LocalDate.class))).stream().findFirst();
        if (delivery.isEmpty()) {
            jdbc.update("""
                UPDATE tenant_expiry_notice SET status = 'DISCARDED', finished_at = UTC_TIMESTAMP(6)
                WHERE tenant_id = :tenant AND id = :id AND status = 'PENDING'
                """, params);
        } else {
            jdbc.update("""
                UPDATE tenant_expiry_notice SET status = 'SENDING', claimed_at = UTC_TIMESTAMP(6)
                WHERE tenant_id = :tenant AND id = :id AND status = 'PENDING'
                """, params);
        }
        return Optional.of(new Claim(id, delivery));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void finish(long tenant, long id, Outcome outcome) {
        jdbc.update("""
            UPDATE tenant_expiry_notice SET status = :status, finished_at = UTC_TIMESTAMP(6)
            WHERE tenant_id = :tenant AND id = :id AND status = 'SENDING'
            """, new MapSqlParameterSource("tenant", tenant).addValue("id", id).addValue("status", outcome.name()));
    }

    private static MapSqlParameterSource dated(long tenant, LocalDate today) {
        return new MapSqlParameterSource("tenant", tenant).addValue("nowDate", today)
            .addValue("noticeUntil", today.plusDays(EXPIRY_NOTICE_DAYS));
    }
}
