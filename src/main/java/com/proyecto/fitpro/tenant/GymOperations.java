package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.UUID;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.OperationsDtos.*;
import static com.proyecto.fitpro.tenant.TenantMembership.Role.*;

@Service
@Transactional(readOnly = true)
class GymOperations {
    private static final int SIZE = 15;
    private static final String PAYMENTS = """
        FROM gym_payment p JOIN cliente c ON c.idCliente=p.client_id AND c.tenant_id=p.tenant_id
        WHERE p.tenant_id=:gym
        """;
    private static final String ATTENDANCE = """
        FROM gym_attendance a JOIN cliente c ON c.idCliente=a.client_id AND c.tenant_id=a.tenant_id
        WHERE a.tenant_id=:gym
        """;
    private static final String PAY_FIELDS = """
        SELECT p.id,p.client_id,CONCAT_WS(' ',c.nombre,c.apellido),p.subscription_id,p.amount,p.method,
               p.received_on,p.created_at,p.voided_at,p.void_reason
        """;
    private static final String ATT_FIELDS = """
        SELECT a.id,a.client_id,CONCAT_WS(' ',c.nombre,c.apellido),a.local_day,a.check_in,a.check_out,
               a.voided_at,a.void_reason
        """;
    private static final RowMapper<Payment> PAY = (rs, n) -> new Payment(rs.getLong(1), rs.getInt(2), rs.getString(3),
        rs.getInt(4), rs.getBigDecimal(5), Method.valueOf(rs.getString(6)), rs.getObject(7, LocalDate.class),
        rs.getObject(9) == null ? PaymentStatus.RECEIVED : PaymentStatus.VOIDED,
        rs.getObject(8, LocalDateTime.class), rs.getObject(9, LocalDateTime.class), rs.getString(10));
    private static final RowMapper<Attendance> VISIT = (rs, n) -> new Attendance(rs.getLong(1),rs.getInt(2),
        rs.getString(3),rs.getObject(4, LocalDate.class),rs.getObject(5, LocalDateTime.class),
        rs.getObject(6, LocalDateTime.class),rs.getObject(7) != null ? AttendanceStatus.VOIDED :
            rs.getObject(6) == null ? AttendanceStatus.OPEN : AttendanceStatus.CLOSED, rs.getString(8));
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ActiveTenantResolver resolver;
    private final NamedParameterJdbcTemplate jdbc;
    private final PlanSubscriptionStore subscriptions;

    GymOperations(ActiveTenantResolver resolver, NamedParameterJdbcTemplate jdbc, PlanSubscriptionStore subscriptions) {
        this.resolver = resolver;
        this.jdbc = jdbc;
        this.subscriptions = subscriptions;
    }

    public ResultPage<Payment> payments(String slug, Integer client, Method method, PaymentStatus status,
                                       LocalDate from, LocalDate to, int page) {
        var gym = resolver.resolve(slug);
        var args = scope(gym.id());
        String where = filter(gym, client, "p.client_id", args) + dates("p.received_on", from, to, args);
        if (method != null) {
            where += " AND p.method=:method";
            args.addValue("method", method.name());
        }
        if (status != null) where += status == PaymentStatus.RECEIVED ? " AND p.voided_at IS NULL" : " AND p.voided_at IS NOT NULL";
        return page(PAY_FIELDS, PAYMENTS + where, "p.received_on DESC,p.id DESC", args, page, PAY);
    }

    public Payment payment(String slug, long id) {
        var gym = resolver.resolve(slug);
        var args = scope(gym.id()).addValue("id", id);
        String where = filter(gym, null, "p.client_id", args);
        return jdbc.query(PAY_FIELDS + PAYMENTS + where + " AND p.id=:id", args, PAY).stream().findFirst()
            .orElseThrow(GymOperations::missing);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Payment pay(String slug, NewPayment input) {
        var gym = manager(resolver.resolveForWrite(slug));
        var today = LocalDate.now(gym.timeZone());
        if (input.receivedOn().isAfter(today) || input.receivedOn().getYear() < 1000) throw invalid("Fecha de recepción inválida");
        var args = scope(gym.id()).addValue("subscription", input.subscriptionId());
        var contract = jdbc.query("""
            SELECT idCliente,importe_contratado,fecha_inicio FROM suscripcion
            WHERE tenant_id=:gym AND idSuscripcion=:subscription FOR UPDATE
            """,args,(rs,n) -> new Contract(rs.getInt(1),rs.getBigDecimal(2),rs.getObject(3,LocalDate.class)))
            .stream().findFirst().orElseThrow(GymOperations::missing);
        args.addValue("key", input.requestKey().toString());
        var replay = jdbc.query(PAY_FIELDS + PAYMENTS + " AND p.request_key=:key", args, PAY).stream().findFirst();
        if (replay.isPresent()) {
            var old = replay.get();
            if (old.subscriptionId() != input.subscriptionId() || old.amount().compareTo(input.amount()) != 0 ||
                old.method() != input.method() || !old.receivedOn().equals(input.receivedOn()))
                throw conflict("La clave de solicitud ya se utilizó con otros datos");
            return old;
        }
        if (input.receivedOn().isBefore(contract.start())) throw invalid("La recepción es anterior al contrato");
        if (input.amount().compareTo(contract.amount().subtract(paid(args))) > 0) throw conflict("El pago supera el saldo pendiente");
        long id = insert("""
            INSERT INTO gym_payment(tenant_id,client_id,subscription_id,request_key,amount,method,received_on,created_at,created_by)
            VALUES(:gym,:client,:subscription,:key,:amount,:method,:date,UTC_TIMESTAMP(6),:actor)
            """, args.addValue("client",contract.client()).addValue("amount",input.amount())
                .addValue("method",input.method().name()).addValue("date",input.receivedOn()).addValue("actor",actor()));
        return paymentById(gym.id(),id);
    }

    private record Contract(int client, BigDecimal amount, LocalDate start) {}

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Payment voidPayment(String slug, long id, String reason) {
        var gym = manager(resolver.resolveForWrite(slug));
        var target = paymentById(gym.id(), id);
        var args = scope(gym.id()).addValue("subscription", target.subscriptionId()).addValue("id", id);
        jdbc.queryForList("SELECT idSuscripcion FROM suscripcion WHERE tenant_id=:gym AND idSuscripcion=:subscription FOR UPDATE",
            args, Integer.class);
        jdbc.update("""
            UPDATE gym_payment SET voided_at=UTC_TIMESTAMP(6),voided_by=:actor,void_reason=:reason
            WHERE tenant_id=:gym AND id=:id AND voided_at IS NULL
            """, args.addValue("actor",actor()).addValue("reason",reason.strip()));
        return paymentById(gym.id(), id);
    }

    public Ledger ledger(String slug, LocalDate from, LocalDate end) {
        var gym = manager(resolver.resolve(slug));
        var period = ReportDtos.Period.resolve(from, end, LocalDate.now(gym.timeZone()));
        return jdbc.queryForObject("""
            SELECT COALESCE(SUM(s.importe_contratado),0),COALESCE(SUM(p.collected),0),
              COALESCE(SUM(s.importe_contratado-COALESCE(p.collected,0)),0),
              (SELECT COALESCE(SUM(amount),0) FROM gym_payment WHERE tenant_id=:gym AND voided_at IS NULL
               AND received_on>=:from AND received_on<:to)
            FROM suscripcion s LEFT JOIN (
              SELECT subscription_id,SUM(amount) AS collected FROM gym_payment
              WHERE tenant_id=:gym AND voided_at IS NULL GROUP BY subscription_id
            ) p ON p.subscription_id=s.idSuscripcion
            WHERE s.tenant_id=:gym AND s.fecha_inicio>=:from AND s.fecha_inicio<:to
            """,scope(gym.id()).addValue("from",period.desde()).addValue("to",period.hastaExclusivo()),
            (rs,n) -> new Ledger(period.desde(),period.hastaExclusivo(),rs.getBigDecimal(1),rs.getBigDecimal(4),
                rs.getBigDecimal(2),rs.getBigDecimal(3)));
    }

    private BigDecimal paid(MapSqlParameterSource args) {
        return jdbc.queryForObject("""
            SELECT COALESCE(SUM(amount),0) FROM gym_payment
            WHERE tenant_id=:gym AND subscription_id=:subscription AND voided_at IS NULL
            """, args, BigDecimal.class);
    }

    public Balance balance(String slug, int id) {
        var gym = resolver.resolve(slug);
        var args = scope(gym.id()).addValue("subscription", id);
        String filter = filter(gym, null, "s.idCliente", args);
        return jdbc.query("""
            SELECT s.importe_contratado, COALESCE((SELECT SUM(p.amount) FROM gym_payment p
              WHERE p.tenant_id=s.tenant_id AND p.subscription_id=s.idSuscripcion AND p.voided_at IS NULL),0)
            FROM suscripcion s WHERE s.tenant_id=:gym AND s.idSuscripcion=:subscription
            """ + filter,args,(rs,n) -> {
                var contracted = rs.getBigDecimal(1);
                var received = rs.getBigDecimal(2);
                return new Balance(contracted, received, contracted.subtract(received));
            }).stream().findFirst().orElseThrow(GymOperations::missing);
    }

    private Payment paymentById(long gym, long id) {
        return jdbc.query(PAY_FIELDS + PAYMENTS + " AND p.id=:id", scope(gym).addValue("id",id), PAY)
            .stream().findFirst().orElseThrow(GymOperations::missing);
    }

    public ResultPage<Attendance> attendance(String slug, Integer client, LocalDate from, LocalDate to, int page) {
        var gym = resolver.resolve(slug);
        var args = scope(gym.id());
        String where = filter(gym, client, "a.client_id", args) + dates("a.local_day", from, to, args);
        if (gym.role() == MEMBER) where += " AND a.voided_at IS NULL";
        return page(ATT_FIELDS,ATTENDANCE + where,"a.id DESC",args,page,VISIT);
    }

    public AttendanceSummary attendanceSummary(String slug) {
        var gym = manager(resolver.resolve(slug));
        var today = LocalDate.now(gym.timeZone());
        return jdbc.queryForObject("""
            SELECT COUNT(CASE WHEN local_day=:today THEN 1 END),
                COUNT(CASE WHEN local_day>=:week THEN 1 END),
                COUNT(CASE WHEN local_day>=:month THEN 1 END)
            FROM gym_attendance WHERE tenant_id=:gym AND voided_at IS NULL AND local_day BETWEEN :start AND :today
            """, scope(gym.id()).addValue("today",today).addValue("week",today.with(DayOfWeek.MONDAY))
                .addValue("month",today.withDayOfMonth(1)).addValue("start",
                    today.with(DayOfWeek.MONDAY).isBefore(today.withDayOfMonth(1)) ? today.with(DayOfWeek.MONDAY) : today.withDayOfMonth(1)),
            (rs,n) -> new AttendanceSummary(today,rs.getLong(1),rs.getLong(2),rs.getLong(3)));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Attendance checkIn(String slug, CheckIn input) {
        var gym = manager(resolver.resolveForWrite(slug));
        return register(gym, input.clientId(), input.requestKey());
    }

    private Attendance register(ActiveTenantResolver.ActiveTenant gym, int client, UUID key) {
        subscriptions.lockClient(gym.id(), client, true);
        var args = scope(gym.id()).addValue("client",client).addValue("key",key.toString());
        var replay = jdbc.query(ATT_FIELDS + ATTENDANCE + " AND a.request_key=:key",args,VISIT).stream().findFirst();
        if (replay.isPresent()) {
            if (replay.get().clientId() != client) throw conflict("La clave ya corresponde a otro socio");
            return replay.get();
        }
        var today = LocalDate.now(gym.timeZone());
        requireSubscription(gym.id(), client, today);
        if (!jdbc.queryForList("SELECT id FROM gym_attendance WHERE tenant_id=:gym AND open_client=:client",args,Long.class).isEmpty())
            throw conflict("El socio ya tiene un ingreso abierto");
        long id = insert("""
            INSERT INTO gym_attendance(tenant_id,client_id,request_key,check_in,local_day,entry_by)
            VALUES(:gym,:client,:key,UTC_TIMESTAMP(6),:day,:actor)
            """,args.addValue("day",today).addValue("actor",actor()));
        return visit(gym.id(),id);
    }

    @Transactional
    public Attendance exit(String slug, long id) {
        var gym = manager(resolver.resolveForWrite(slug));
        visit(gym.id(),id);
        jdbc.update("""
            UPDATE gym_attendance SET check_out=UTC_TIMESTAMP(6),exit_by=:actor
            WHERE tenant_id=:gym AND id=:id AND check_out IS NULL AND voided_at IS NULL
            """,scope(gym.id()).addValue("id",id).addValue("actor",actor()));
        return visitCurrent(gym.id(),id);
    }

    @Transactional
    public Attendance voidAttendance(String slug, long id, String reason) {
        var gym = manager(resolver.resolveForWrite(slug));
        visit(gym.id(),id);
        jdbc.update("""
            UPDATE gym_attendance SET voided_at=UTC_TIMESTAMP(6),voided_by=:actor,void_reason=:reason
            WHERE tenant_id=:gym AND id=:id AND voided_at IS NULL
            """,scope(gym.id()).addValue("id",id).addValue("actor",actor()).addValue("reason",reason.strip()));
        return visitCurrent(gym.id(),id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Token issue(String slug, int client) {
        var gym = manager(resolver.resolveForWrite(slug));
        subscriptions.lockClient(gym.id(),client,true);
        requireSubscription(gym.id(),client,LocalDate.now(gym.timeZone()));
        var args = scope(gym.id()).addValue("client",client).addValue("actor",actor());
        jdbc.update("DELETE FROM gym_checkin_token WHERE tenant_id=:gym AND expires_at<UTC_TIMESTAMP(6)-INTERVAL 10 MINUTE LIMIT 100",args);
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("""
            INSERT INTO gym_checkin_token(token_hash,tenant_id,client_id,issued_by,expires_at)
            VALUES(:hash,:gym,:client,:actor,UTC_TIMESTAMP(6)+INTERVAL 2 MINUTE)
            """,args.addValue("hash",hash(token)));
        return new Token(token,120);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Attendance redeem(String slug, String token) {
        var gym = resolver.resolveForWrite(slug);
        if (gym.role() != MEMBER) throw denied();
        int client = subscriptions.ownClient(gym.id(),actor());
        subscriptions.lockClient(gym.id(),client,true);
        int changed = jdbc.update("""
            UPDATE gym_checkin_token SET consumed_at=UTC_TIMESTAMP(6)
            WHERE token_hash=:hash AND tenant_id=:gym AND client_id=:client
              AND consumed_at IS NULL AND expires_at>UTC_TIMESTAMP(6)
            """,scope(gym.id()).addValue("client",client).addValue("hash",hash(token)));
        if (changed != 1) throw conflict("El código no es válido, venció o ya se utilizó");
        var visit = register(gym,client,UUID.randomUUID());
        jdbc.update("UPDATE gym_checkin_token SET visit_id=:visit WHERE token_hash=:hash AND tenant_id=:gym AND client_id=:client",
            scope(gym.id()).addValue("client",client).addValue("hash",hash(token)).addValue("visit",visit.id()));
        return visit;
    }

    public Attendance reconcile(String slug, String token) {
        var gym = resolver.resolve(slug);
        if (gym.role() != MEMBER) throw denied();
        int client = subscriptions.ownClient(gym.id(),actor());
        return jdbc.queryForList("""
            SELECT visit_id FROM gym_checkin_token WHERE token_hash=:hash AND tenant_id=:gym AND client_id=:client
                AND visit_id IS NOT NULL AND expires_at > UTC_TIMESTAMP(6) - INTERVAL 10 MINUTE
            """,scope(gym.id()).addValue("client",client).addValue("hash",hash(token)),Long.class)
            .stream().findFirst().map(id -> visit(gym.id(),id)).filter(row -> row.status() != AttendanceStatus.VOIDED)
            .orElseThrow(GymOperations::missing);
    }

    private void requireSubscription(long gym, int client, LocalDate today) {
        if (subscriptions.currentSubscription(gym,client,today).isEmpty()) throw conflict("El socio requiere una suscripción vigente");
    }

    private Attendance visit(long gym, long id) { return visitById(gym,id,""); }
    private Attendance visitCurrent(long gym, long id) { return visitById(gym,id," FOR UPDATE"); }
    private Attendance visitById(long gym, long id, String lock) {
        return jdbc.query(ATT_FIELDS + ATTENDANCE + " AND a.id=:id" + lock,scope(gym).addValue("id",id),VISIT)
            .stream().findFirst().orElseThrow(GymOperations::missing);
    }

    private String filter(ActiveTenantResolver.ActiveTenant gym, Integer requested, String field, MapSqlParameterSource args) {
        Integer client = gym.role() == MEMBER ? Integer.valueOf(subscriptions.ownClient(gym.id(),actor())) : requested;
        if (gym.role() != MEMBER) manager(gym);
        if (client == null) return "";
        if (client < 1) throw invalid("Socio inválido");
        args.addValue("client",client);
        return " AND " + field + "=:client";
    }

    private static String dates(String field, LocalDate from, LocalDate to, MapSqlParameterSource args) {
        if ((from != null && from.getYear() < 1000) || (to != null && to.getYear() < 1000) ||
            (from != null && to != null && from.isAfter(to))) throw invalid("Rango de fechas inválido");
        if (from != null) args.addValue("from",from);
        if (to != null) args.addValue("to",to);
        return (from == null ? "" : " AND " + field + ">=:from") + (to == null ? "" : " AND " + field + "<=:to");
    }

    private <T> ResultPage<T> page(String fields,String from,String order,MapSqlParameterSource args,int page,RowMapper<T> mapper) {
        if (page < 0) throw invalid("Página inválida");
        long total = jdbc.queryForObject("SELECT COUNT(*) " + from,args,Long.class);
        var items = jdbc.query(fields + from + " ORDER BY " + order + " LIMIT :size OFFSET :offset",
            args.addValue("size",SIZE).addValue("offset",(long)page * SIZE),mapper);
        return new ResultPage<>(items,page,SIZE,total);
    }

    private long insert(String sql, MapSqlParameterSource args) {
        var key = new GeneratedKeyHolder();
        jdbc.update(sql,args,key,new String[]{"id"});
        return key.getKey().longValue();
    }

    private static long actor() { return ActiveTenantResolver.requirePrincipal().identityId(); }
    private static ActiveTenantResolver.ActiveTenant manager(ActiveTenantResolver.ActiveTenant gym) {
        if (gym.role() != GYM_OWNER && gym.role() != GYM_ADMIN) throw denied();
        return gym;
    }
    private static AccessDeniedException denied() { return new AccessDeniedException("Operación no autorizada"); }
    private static MapSqlParameterSource scope(long gym) { return new MapSqlParameterSource("gym",gym); }
    private static ResponseStatusException invalid(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,message); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT,message); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND,"Registro no disponible"); }
    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
