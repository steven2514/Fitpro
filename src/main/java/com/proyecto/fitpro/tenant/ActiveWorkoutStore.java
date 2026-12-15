package com.proyecto.fitpro.tenant;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.proyecto.fitpro.tenant.ActiveWorkoutData.*;

@Repository
class ActiveWorkoutStore {
    record Scope(long tenant, long identity) {}
    record Receipt(long id, String hash) {}
    record HistoryRow(Instant endedAt, List<ActualSet> sets) {}

    private static final String OWNER = "identity_id=:identity AND tenant_id=:tenant";
    private static final String SESSION = "SELECT * FROM workout_session WHERE " + OWNER;
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    ActiveWorkoutStore(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    Optional<Stored> session(Scope scope, long id, boolean lock) {
        return scoped(SESSION + " AND id=:id" + (lock ? " FOR UPDATE" : ""), scope)
            .param("id", id).query(row()).optional();
    }

    Optional<Stored> open(Scope scope, boolean lock) {
        return scoped(SESSION + " AND open_slot=1" + (lock ? " FOR UPDATE" : ""), scope).query(row()).optional();
    }

    List<Listing> history(Scope scope) {
        return scoped("""
            SELECT id, status, JSON_UNQUOTE(JSON_EXTRACT(planned_snapshot, '$.title')) AS title, started_at, ended_at
            FROM workout_session WHERE
            """ + OWNER + " AND status IN ('FINISHED','ENDED_EARLY') ORDER BY ended_at DESC, id DESC LIMIT 30", scope)
            .query((rs, i) -> new Listing(rs.getLong("id"), Status.valueOf(rs.getString("status")),
                rs.getString("title"), time(rs, "started_at"), time(rs, "ended_at"))).list();
    }

    long insert(Scope scope, Snapshot plan, Journal journal, Instant now) {
        var key = new GeneratedKeyHolder();
        scoped("""
            INSERT INTO workout_session(tenant_id, identity_id, status, started_at, running_since, planned_snapshot, journal)
            VALUES(:tenant,:identity,'ACTIVE',:now,:now,:plan,:journal)
            """, scope).param("now", sqlTime(now)).param("plan", json.writeValueAsString(plan))
            .param("journal", json.writeValueAsString(journal)).update(key, "id");
        return key.getKey().longValue();
    }

    int update(Scope scope, Stored before, Status status, Instant runningSince, Instant endedAt,
               long banked, Journal journal) {
        return scoped("""
            UPDATE workout_session SET status=:status, running_since=:running, ended_at=:ended,
                effective_millis=:banked, journal=:journal, revision=revision+1
            WHERE
            """ + OWNER + " AND id=:id AND revision=:revision", scope)
            .param("status", status.name()).param("running", sqlTime(runningSince)).param("ended", sqlTime(endedAt))
            .param("banked", banked).param("journal", json.writeValueAsString(journal))
            .param("id", before.id()).param("revision", before.revision()).update();
    }

    Optional<Receipt> receipt(Scope scope, UUID key) {
        return scoped("SELECT session_id, fingerprint FROM workout_session_command WHERE " + OWNER
                      + " AND request_key=:key", scope).param("key", key.toString())
            .query((rs, i) -> new Receipt(rs.getLong(1), rs.getString(2))).optional();
    }

    void receipt(Scope scope, UUID key, long id, String hash) {
        scoped("""
             INSERT INTO workout_session_command(identity_id, tenant_id, request_key, session_id, fingerprint)
             VALUES(:identity,:tenant,:key,:id,:hash)
             """, scope).param("key", key.toString()).param("id", id).param("hash", hash).update();
    }

    void index(Scope scope, long id, int position, String key, Instant endedAt, List<ActualSet> sets) {
        scoped("""
            INSERT INTO workout_exercise_history(identity_id, tenant_id, session_id, exercise_key, position, ended_at, completed_sets)
            VALUES(:identity,:tenant,:id,:key,:position,:ended,:sets)
            """, scope).param("id", id).param("position", position).param("key", key)
            .param("ended", sqlTime(endedAt)).param("sets", json.writeValueAsString(sets)).update();
    }

    List<HistoryRow> previous(Scope scope, String key, long current) {
        return scoped("""
            WITH recent AS (
                SELECT session_id FROM workout_exercise_history WHERE
            """ + OWNER + """
                 AND exercise_key=:key AND session_id<>:current
                 ORDER BY ended_at DESC, session_id DESC LIMIT 1
            )
            SELECT ended_at, completed_sets FROM workout_exercise_history WHERE
            """ + OWNER + """
                 AND exercise_key=:key AND session_id=(SELECT session_id FROM recent) ORDER BY position
            """, scope).param("key", key).param("current", current)
            .query((rs, i) -> new HistoryRow(time(rs, "ended_at"),
                json.readValue(rs.getString("completed_sets"), new TypeReference<List<ActualSet>>() {}))).list();
    }

    private JdbcClient.StatementSpec scoped(String sql, Scope scope) {
        return jdbc.sql(sql).param("tenant", scope.tenant()).param("identity", scope.identity());
    }

    private RowMapper<Stored> row() {
        return (rs, i) -> new Stored(rs.getLong("id"), Status.valueOf(rs.getString("status")), rs.getInt("revision"),
            time(rs, "started_at"), time(rs, "running_since"), time(rs, "ended_at"), rs.getLong("effective_millis"),
            json.readValue(rs.getString("planned_snapshot"), Snapshot.class), json.readValue(rs.getString("journal"), Journal.class));
    }

    private static LocalDateTime sqlTime(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant time(ResultSet rs, String column) throws SQLException {
        var value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
