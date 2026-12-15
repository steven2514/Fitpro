package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
class PersonalWorkouts {
    record Item(long id, String name, PersonalWorkoutPlan.Method method, int revision) {}
    record Detail(long id, String name, PersonalWorkoutPlan.Method method, int revision,
                  List<PersonalWorkoutPlan.Day> days) {}
    private record Owner(long identity, long tenant) {}

    private final JdbcClient jdbc;
    private final ActiveTenantResolver tenants;
    private final WorkoutStore catalog;
    private final ObjectMapper json;

    PersonalWorkouts(JdbcClient jdbc, ActiveTenantResolver tenants, WorkoutStore catalog, ObjectMapper json) {
        this.jdbc = jdbc;
        this.tenants = tenants;
        this.catalog = catalog;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public List<Item> list(String slug) {
        return scoped("SELECT id, name, method, revision FROM personal_workout", " ORDER BY updated_at DESC, id DESC", owner(slug, false))
            .query((rs, row) -> new Item(rs.getLong(1), rs.getString(2),
                PersonalWorkoutPlan.Method.valueOf(rs.getString(3)), rs.getInt(4))).list();
    }

    @Transactional(readOnly = true)
    public Detail read(String slug, long id) { return read(owner(slug, false), id); }

    @Transactional(readOnly = true)
    public OperationalProfileDtos.ResultPage<WorkoutDtos.CatalogEntry> catalog(String slug, String q, int page) {
        return catalog.catalog(owner(slug, false).tenant(), q.strip(), "", page, 15);
    }

    @Transactional
    public Detail create(String slug, PersonalWorkoutPlan input) {
        var owner = owner(slug, true);
        return insert(owner, input.name(), input.method(), identify(owner, input.days(), List.of()));
    }

    @Transactional
    public Detail update(String slug, long id, PersonalWorkoutPlan input) {
        var owner = owner(slug, true);
        var current = read(owner, id);
        if (input.revision() == null || current.revision() != input.revision()) throw staleRevision();
        int changed = scoped("UPDATE personal_workout SET name=:name, method=:method, weekly_plan=:plan,"
                + " revision=revision+1, updated_at=UTC_TIMESTAMP(6)", " AND id=:id AND revision=:revision", owner)
            .param("id", id).param("revision", input.revision())
            .param("name", input.name().strip()).param("method", input.method().name())
            .param("plan", json.writeValueAsString(identify(owner, input.days(), current.days()))).update();
        if (changed != 1) throw staleRevision();
        return read(owner, id);
    }

    @Transactional
    public Detail duplicate(String slug, long id) {
        var owner = owner(slug, true);
        var original = read(owner, id);
        String prefix = "Copia de ";
        String name = original.name();
        int length = Math.min(name.codePointCount(0, name.length()), 100 - prefix.length());
        return insert(owner, prefix + name.substring(0, name.offsetByCodePoints(0, length)),
            original.method(), original.days());
    }

    @Transactional
    public void delete(String slug, long id) {
        if (scoped("DELETE FROM personal_workout", owner(slug, true), id).update() == 0) throw missing();
    }

    private Detail insert(Owner owner, String name, PersonalWorkoutPlan.Method method,
                          List<PersonalWorkoutPlan.Day> days) {
        if (scoped("SELECT COUNT(*) FROM personal_workout", "", owner).query(Long.class).single() >= 100) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Alcanzaste el límite de 100 rutinas personales.");
        }
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO personal_workout(tenant_id, identity_id, name, method, weekly_plan, updated_at)
                VALUES (:tenant, :identity, :name, :method, :plan, UTC_TIMESTAMP(6))
                """).param("tenant", owner.tenant()).param("identity", owner.identity())
            .param("name", name.strip()).param("method", method.name())
            .param("plan", json.writeValueAsString(days)).update(key, "id");
        return read(owner, key.getKey().longValue());
    }

    private Detail read(Owner owner, long id) {
        return scoped("SELECT id, name, method, revision, weekly_plan FROM personal_workout", owner, id)
            .query((rs, row) -> new Detail(rs.getLong(1), rs.getString(2),
                PersonalWorkoutPlan.Method.valueOf(rs.getString(3)), rs.getInt(4),
                normalizeStored(id, json.readValue(rs.getString(5), new TypeReference<List<PersonalWorkoutPlan.Day>>() {}))))
            .optional().orElseThrow(PersonalWorkouts::missing);
    }

    private List<PersonalWorkoutPlan.Day> identify(Owner owner, List<PersonalWorkoutPlan.Day> days,
                                                    List<PersonalWorkoutPlan.Day> previous) {
        Map<UUID, PersonalWorkoutPlan.Exercise> existing = previous.stream().flatMap(day -> day.exercises().stream())
            .collect(Collectors.toMap(PersonalWorkoutPlan.Exercise::id, Function.identity()));
        var used = new HashSet<UUID>();
        var verifiedCatalog = new HashSet<Long>();
        return days.stream().map(day -> new PersonalWorkoutPlan.Day(day.title(), day.type(), day.exercises().stream()
            .map(exercise -> {
                if (exercise.id() == null) {
                    if (exercise.catalogId() != null && verifiedCatalog.add(exercise.catalogId())) {
                        catalog.catalogEntry(owner.tenant(), exercise.catalogId());
                    }
                    return exercise.withId(UUID.randomUUID());
                }
                var original = existing.get(exercise.id());
                if (original == null || !used.add(exercise.id()) || !Objects.equals(original.catalogId(), exercise.catalogId())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identificador de ejercicio no válido para esta rutina");
                }
                return exercise.withId(exercise.id());
            }).toList())).toList();
    }

    static List<PersonalWorkoutPlan.Day> normalizeStored(long workoutId, List<PersonalWorkoutPlan.Day> days) {
        return IntStream.range(0, days.size()).mapToObj(dayIndex -> {
            var day = days.get(dayIndex);
            var exercises = IntStream.range(0, day.exercises().size()).mapToObj(position -> {
                var exercise = day.exercises().get(position);
                UUID id = exercise.id();
                if (id == null) {
                    String key = "ritunex:personal:" + workoutId + ":" + dayIndex + ":" + position;
                    id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
                }
                return exercise.withId(id);
            }).toList();
            return new PersonalWorkoutPlan.Day(day.title(), day.type(), exercises);
        }).toList();
    }

    private JdbcClient.StatementSpec scoped(String sql, String suffix, Owner owner) {
        return jdbc.sql(sql + " WHERE tenant_id=:tenant AND identity_id=:identity" + suffix)
            .param("tenant", owner.tenant()).param("identity", owner.identity());
    }

    private JdbcClient.StatementSpec scoped(String sql, Owner owner, long id) {
        return scoped(sql, " AND id=:id", owner).param("id", id);
    }

    private Owner owner(String slug, boolean write) {
        var gym = write ? tenants.resolveForWrite(slug) : tenants.resolve(slug);
        if (gym.role() != TenantMembership.Role.MEMBER) throw new AccessDeniedException("Requiere una membresía de socio");
        return new Owner(ActiveTenantResolver.requirePrincipal().identityId(), gym.id());
    }

    private static ResponseStatusException staleRevision() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "La rutina cambió. Cierra el editor y vuelve a abrirlo.");
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Rutina personal no disponible");
    }
}
