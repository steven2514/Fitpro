package com.proyecto.fitpro.tenant;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;

@Service
@Transactional(readOnly = true)
class PlatformAdmin {
    record Dashboard(long registered, long active, long suspended, long linkedUsers) {}
    record Gym(long id, String name, String slug, String zone, Tenant.Status status) {}
    record Identity(long id, String email, String status, boolean platformAdmin) {}
    record Membership(long identityId, String email, String role, String status) {}
    record Audit(long id, long actorId, Long gymId, Long identityId, String action, String before, String after,
                 LocalDateTime createdUtc) {}

    private static final int PAGE_SIZE = 15;
    private static final String GYM_FIELDS = "SELECT id, name, slug, time_zone, status ";
    private static final String IDENTITY_FIELDS = "SELECT id, email, status, platform_role ";
    private static final String MEMBERSHIP_FIELDS = "SELECT i.id, i.email, m.role, m.status ";
    private static final String MEMBERSHIPS = """
        FROM tenant_membership m JOIN global_identity i ON i.id = m.identity_id WHERE m.tenant_id = :id
        """;
    private static final RowMapper<Gym> GYM = (rs, row) -> new Gym(rs.getLong(1), rs.getString(2), rs.getString(3),
        rs.getString(4), Tenant.Status.valueOf(rs.getString(5)));
    private static final RowMapper<Identity> IDENTITY = (rs, row) ->
        new Identity(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4) != null);
    private static final RowMapper<Membership> MEMBERSHIP = (rs, row) ->
        new Membership(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4));

    private final NamedParameterJdbcTemplate jdbc;
    private final PlatformMfa mfa;

    PlatformAdmin(NamedParameterJdbcTemplate jdbc, PlatformMfa mfa) {
        this.jdbc = jdbc;
        this.mfa = mfa;
    }

    private long authorize(boolean writing) {
        var principal = ActiveTenantResolver.requirePrincipal();
        var params = id(principal.identityId()).addValue("version", principal.credentialVersion());
        if (jdbc.queryForList("""
            SELECT id FROM global_identity
            WHERE id = :id AND credential_version = :version AND status = 'ACTIVE' AND platform_role = 'SUPER_ADMIN'
            """ + (writing ? " FOR SHARE" : ""), params, Long.class).isEmpty()) {
            throw new AccessDeniedException("Acceso reservado a la administración de plataforma");
        }
        mfa.requireVerified(principal);
        return principal.identityId();
    }

    public Dashboard dashboard() {
        authorize(false);
        return jdbc.queryForObject("""
            SELECT COUNT(*), COUNT(CASE WHEN status = 'ACTIVE' THEN 1 END),
                COUNT(CASE WHEN status = 'SUSPENDED' THEN 1 END),
                (SELECT COUNT(DISTINCT identity_id) FROM tenant_membership WHERE status = 'ACTIVE')
            FROM tenant
            """, new MapSqlParameterSource(), (rs, row) ->
            new Dashboard(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)));
    }

    public ResultPage<Gym> gyms(String query, Tenant.Status status, int page) {
        authorize(false);
        return page(GYM_FIELDS, """
            FROM tenant WHERE (:q = '' OR LOCATE(LOWER(:q), LOWER(CONCAT_WS(' ', name, slug))) > 0)
            """ +
            (status == null ? "" : " AND status = :status"), "id DESC", search(query)
                .addValue("status", status == null ? null : status.name()), page, GYM);
    }

    public ResultPage<Identity> identities(String query, int page) {
        authorize(false);
        return page(IDENTITY_FIELDS, "FROM global_identity WHERE (:q = '' OR LOCATE(LOWER(:q), LOWER(email)) > 0)",
            "id DESC", search(query), page, IDENTITY);
    }

    public Gym gymDetails(long id) {
        authorize(false);
        return gym(id, false);
    }

    public ResultPage<Membership> memberships(long gym, int page) {
        authorize(false);
        gym(gym, false);
        return page(MEMBERSHIP_FIELDS, MEMBERSHIPS, "i.email, i.id", id(gym), page, MEMBERSHIP);
    }

    public ResultPage<Audit> audit(int page) {
        authorize(false);
        return page("SELECT id, actor_id, tenant_id, identity_id, action, state_before, state_after, created_at ",
            "FROM platform_audit", "id DESC", new MapSqlParameterSource(), page, (rs, row) -> new Audit(rs.getLong(1),
                rs.getLong(2), rs.getObject(3, Long.class), rs.getObject(4, Long.class), rs.getString(5),
                rs.getString(6), rs.getString(7), rs.getObject(8, LocalDateTime.class)));
    }

    @Transactional
    public Gym create(PlatformController.CreateGym input) {
        long actor = authorize(true);
        if (!Tenant.validSlug(input.slug())) throw problem(HttpStatus.BAD_REQUEST, "Identificador de gimnasio inválido");
        var owner = identity(input.ownerId(), true);
        requireActive(owner);
        var args = gymFields(input.gym()).addValue("slug", input.slug());
        var key = new GeneratedKeyHolder();
        try {
            jdbc.update("""
                INSERT INTO tenant (name, slug, status, time_zone, created_at, updated_at)
                VALUES (:name,:slug,'ACTIVE',:zone,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, args, key, new String[]{"id"});
        } catch (DuplicateKeyException e) {
            throw problem(HttpStatus.CONFLICT, "El identificador del gimnasio ya existe");
        }
        long gym = key.getKey().longValue();
        audit(actor, gym, null, "GYM_CREATED", null, "ACTIVE");
        insertMembership(gym, owner.id(), TenantMembership.Role.GYM_OWNER);
        audit(actor, gym, owner.id(), "MEMBERSHIP_CREATED", null, "GYM_OWNER");
        return gym(gym, false);
    }

    @Transactional
    public Gym edit(long gym, PlatformController.GymInput input) {
        long actor = authorize(true);
        var current = gym(gym, true);
        requireAvailable(current);
        var args = gymFields(input).addValue("id", gym);
        if (current.name().equals(args.getValue("name")) && current.zone().equals(args.getValue("zone"))) return current;
        jdbc.update("UPDATE tenant SET name=:name, time_zone=:zone, updated_at=UTC_TIMESTAMP(6) WHERE id=:id", args);
        audit(actor, gym, null, "GYM_UPDATED", null, null);
        return gym(gym, false);
    }

    @Transactional
    public Gym gymStatus(long gym, Tenant.Status status) {
        long actor = authorize(true);
        var current = gym(gym, true);
        if (status == Tenant.Status.ARCHIVED || current.status() == Tenant.Status.ARCHIVED)
            throw problem(HttpStatus.CONFLICT, "Los gimnasios archivados no se modifican desde esta operación");
        if (current.status() == status) return current;
        jdbc.update("UPDATE tenant SET status=:status, updated_at=UTC_TIMESTAMP(6) WHERE id=:id",
            id(gym).addValue("status", status.name()));
        audit(actor, gym, null, "GYM_STATUS", current.status().name(), status.name());
        return gym(gym, false);
    }

    @Transactional
    public Identity identityStatus(long id, GlobalIdentity.Status status) {
        long actor = authorize(true);
        var current = identity(id, true);
        if (current.platformAdmin()) throw problem(HttpStatus.CONFLICT, "Las cuentas de plataforma se administran por separado");
        if (current.status().equals(status.name())) return current;
        if (status == GlobalIdentity.Status.DISABLED && !jdbc.queryForList("""
            SELECT id FROM tenant_membership WHERE identity_id = :id AND role = 'GYM_OWNER' AND status = 'ACTIVE'
            """, id(id), Long.class).isEmpty()) {
            throw problem(HttpStatus.CONFLICT, "Reasigna las responsabilidades de propietario antes de desactivar la identidad");
        }
        jdbc.update("""
            UPDATE global_identity SET status=:status, credential_version=credential_version+1,
                updated_at=UTC_TIMESTAMP(6) WHERE id=:id
            """, id(id).addValue("status", status.name()));
        audit(actor, null, id, "IDENTITY_STATUS", current.status(), status.name());
        return identity(id, false);
    }

    @Transactional
    public Membership link(long gymId, long identityId, PlatformController.LinkInput input) {
        long actor = authorize(true);
        requireAvailable(gym(gymId, true));
        var person = identity(identityId, true);
        var args = id(gymId).addValue("identity", identityId).addValue("status", input.status().name());
        var old = jdbc.query(MEMBERSHIP_FIELDS + MEMBERSHIPS + " AND i.id=:identity", args, MEMBERSHIP).stream().findFirst();
        if (input.status() == TenantMembership.Status.INVITED || input.status() == TenantMembership.Status.REVOKED)
            throw problem(HttpStatus.BAD_REQUEST, "Selecciona activar o suspender");
        if (input.status() == TenantMembership.Status.ACTIVE) requireActive(person);
        if (old.isEmpty()) {
            if (input.status() != TenantMembership.Status.ACTIVE)
                throw problem(HttpStatus.BAD_REQUEST, "Una vinculación nueva debe estar activa");
            insertMembership(gymId, identityId, input.role());
            audit(actor, gymId, identityId, "MEMBERSHIP_CREATED", null, input.role().name());
        } else {
            var previous = old.get();
            if (!previous.role().equals(input.role().name()) || previous.status().equals("REVOKED") || previous.status().equals("INVITED"))
                throw problem(HttpStatus.CONFLICT, "La vinculación conserva su rol. Las invitaciones y revocaciones siguen su propio flujo");
            if (previous.status().equals(input.status().name())) return previous;
            if (input.role() == TenantMembership.Role.GYM_OWNER && input.status() == TenantMembership.Status.SUSPENDED &&
                jdbc.queryForList("""
                    SELECT m.id FROM tenant_membership m JOIN global_identity i ON i.id=m.identity_id
                    WHERE m.tenant_id=:id AND m.identity_id<>:identity AND m.role='GYM_OWNER'
                        AND m.status='ACTIVE' AND i.status='ACTIVE' LIMIT 1
                    """, args, Long.class).isEmpty())
                throw problem(HttpStatus.CONFLICT, "El gimnasio debe conservar un propietario activo");
            jdbc.update("""
                UPDATE tenant_membership SET status=:status, updated_at=UTC_TIMESTAMP(6)
                WHERE tenant_id=:id AND identity_id=:identity
                """, args);
            audit(actor, gymId, identityId, "MEMBERSHIP_STATUS", previous.status(), input.status().name());
        }
        return jdbc.queryForObject(MEMBERSHIP_FIELDS + MEMBERSHIPS + " AND i.id=:identity", args, MEMBERSHIP);
    }

    private void insertMembership(long gym, long identity, TenantMembership.Role role) {
        jdbc.update("""
            INSERT INTO tenant_membership (tenant_id, identity_id, role, status, created_at, updated_at)
            VALUES (:id,:identity,:role,'ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
            """, id(gym).addValue("identity", identity).addValue("role", role.name()));
    }

    private void audit(long actor, Long gym, Long identity, String action, String before, String after) {
        jdbc.update("""
            INSERT INTO platform_audit (actor_id, tenant_id, identity_id, action, state_before, state_after, created_at)
            VALUES (:actor,:gym,:identity,:action,:before,:after,UTC_TIMESTAMP(6))
            """, new MapSqlParameterSource("actor", actor).addValue("gym", gym).addValue("identity", identity)
            .addValue("action", action).addValue("before", before).addValue("after", after));
    }

    private Gym gym(long gym, boolean lock) {
        return jdbc.query(GYM_FIELDS + "FROM tenant WHERE id=:id" + (lock ? " FOR UPDATE" : ""), id(gym), GYM)
            .stream().findFirst().orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "Gimnasio no encontrado"));
    }

    private Identity identity(long identity, boolean lock) {
        return jdbc.query(IDENTITY_FIELDS + "FROM global_identity WHERE id=:id" + (lock ? " FOR UPDATE" : ""),
            id(identity), IDENTITY).stream().findFirst()
            .orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "Identidad no encontrada"));
    }

    private static void requireActive(Identity identity) {
        if (!identity.status().equals("ACTIVE") || identity.platformAdmin())
            throw problem(HttpStatus.CONFLICT, "Selecciona una identidad activa sin privilegios de plataforma");
    }

    private static void requireAvailable(Gym gym) {
        if (gym.status() == Tenant.Status.ARCHIVED)
            throw problem(HttpStatus.CONFLICT, "El gimnasio está archivado");
    }

    private static MapSqlParameterSource id(long id) { return new MapSqlParameterSource("id", id); }

    private static MapSqlParameterSource gymFields(PlatformController.GymInput input) {
        try {
            return new MapSqlParameterSource("name", input.name().strip()).addValue("zone", ZoneId.of(input.zone().strip()).getId());
        } catch (DateTimeException e) {
            throw problem(HttpStatus.BAD_REQUEST, "Zona horaria inválida");
        }
    }

    private static MapSqlParameterSource search(String query) {
        String term = query == null ? "" : query.strip();
        if (term.length() > 254) throw problem(HttpStatus.BAD_REQUEST, "Búsqueda demasiado larga");
        return new MapSqlParameterSource("q", term);
    }

    private <T> ResultPage<T> page(String fields, String from, String order, MapSqlParameterSource args, int page,
                                    RowMapper<T> row) {
        if (page < 0) throw problem(HttpStatus.BAD_REQUEST, "Página inválida");
        long total = jdbc.queryForObject("SELECT COUNT(*) " + from, args, Long.class);
        var items = jdbc.query(fields + from + " ORDER BY " + order + " LIMIT :size OFFSET :offset",
            args.addValue("size", PAGE_SIZE).addValue("offset", (long) page * PAGE_SIZE), row);
        return new ResultPage<>(items, page, PAGE_SIZE, total);
    }

    private static ResponseStatusException problem(HttpStatus status, String detail) {
        return new ResponseStatusException(status, detail);
    }
}
