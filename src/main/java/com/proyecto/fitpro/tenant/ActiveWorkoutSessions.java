package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.proyecto.fitpro.tenant.ActiveWorkoutData.*;
import static com.proyecto.fitpro.tenant.ActiveWorkoutStore.Scope;

@Service
class ActiveWorkoutSessions {
    private final ActiveWorkoutStore store;
    private final ActiveTenantResolver tenants;
    private final PersonalWorkouts personal;
    private final TenantWorkouts assigned;
    private final WorkoutStore catalog;
    private final ObjectMapper json;
    private final GlobalIdentityRepository identities;

    ActiveWorkoutSessions(ActiveWorkoutStore store, ActiveTenantResolver tenants, PersonalWorkouts personal,
                          TenantWorkouts assigned, WorkoutStore catalog, ObjectMapper json, GlobalIdentityRepository identities) {
        this.store = store;
        this.tenants = tenants;
        this.personal = personal;
        this.assigned = assigned;
        this.catalog = catalog;
        this.json = json;
        this.identities = identities;
    }

    @Transactional(readOnly = true)
    public View current(String slug) {
        return store.open(scope(slug, false), false).map(value -> value.view(Instant.now())).orElse(null);
    }

    @Transactional(readOnly = true)
    public View read(String slug, long id) { return load(scope(slug, false), id, false).view(Instant.now()); }

    @Transactional(readOnly = true)
    public List<Listing> history(String slug) { return store.history(scope(slug, false)); }

    @Transactional(readOnly = true)
    public Previous previous(String slug, long id, UUID exercise) {
        var owner = scope(slug, false);
        var current = load(owner, id, false);
        var entry = current.journal().exercises().stream().filter(item -> item.id().equals(exercise)).findFirst()
            .orElseThrow(ActiveWorkoutSessions::missing);
        var rows = store.previous(owner, exerciseKey(current.planned(), entry), id);
        return rows.isEmpty() ? null : new Previous(rows.getFirst().endedAt(),
            rows.stream().map(ActiveWorkoutStore.HistoryRow::sets).toList());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public View start(String slug, Start request) {
        var owner = scope(slug, true);
        String hash = fingerprint("start", 0, request);
        // The generated unique slot also protects concurrent writes outside this service.
        var existing = store.open(owner, true);
        var receipt = store.receipt(owner, request.requestKey());
        if (receipt.isPresent()) return replay(owner, receipt.get(), hash);
        if (existing.isPresent()) throw conflict("Ya tienes un entrenamiento en curso. Reanúdalo para continuar.");
        var plan = snapshot(slug, request);
        Instant now = Instant.now();
        long id = store.insert(owner, plan, initialJournal(plan), now);
        store.receipt(owner, request.requestKey(), id, hash);
        return load(owner, id, true).view(now);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public View command(String slug, long id, Command command) {
        var owner = scope(slug, true);
        var before = load(owner, id, true);
        String hash = fingerprint("command", id, command);
        var receipt = store.receipt(owner, command.requestKey());
        if (receipt.isPresent()) return replay(owner, receipt.get(), hash);
        if (before.revision() != command.revision()) throw conflict("El entrenamiento cambió en otro dispositivo.");
        if (!before.status().open()) throw conflict("El entrenamiento ya está cerrado.");
        var status = transition(before.status(), command.action());
        var journal = command.journal() == null ? before.journal() : command.journal();
        validateJournal(owner, before.journal(), journal);
        Instant now = Instant.now();
        Instant running = status == Status.ACTIVE
            ? (before.status() == Status.ACTIVE ? before.runningSince() : now) : null;
        long banked = status == Status.ACTIVE ? before.bankedMillis() : before.effective(now);
        Instant ended = status.open() ? null : now;
        if (store.update(owner, before, status, running, ended, banked, journal) != 1) {
            throw conflict("El entrenamiento cambió en otro dispositivo.");
        }
        if (status.finished()) indexHistory(owner, id, before.planned(), journal, now);
        store.receipt(owner, command.requestKey(), id, hash);
        return load(owner, id, true).view(now);
    }

    private View replay(Scope owner, ActiveWorkoutStore.Receipt receipt, String hash) {
        if (!receipt.hash().equals(hash)) throw conflict("La clave de solicitud ya se usó para otro cambio.");
        return load(owner, receipt.id(), true).view(Instant.now());
    }

    private Snapshot snapshot(String slug, Start input) {
        return switch (input.source()) {
            case FREE -> {
                if (input.routineId() != null || input.day() != null) throw invalid("El entrenamiento libre no requiere rutina.");
                yield new Snapshot(Source.FREE, null, null, null, "Entrenamiento libre", List.of());
            }
            case PERSONAL -> {
                if (input.routineId() == null || input.day() == null) throw invalid("Selecciona una rutina y un día.");
                var plan = personal.read(slug, input.routineId());
                var day = plan.days().get(input.day());
                yield new Snapshot(Source.PERSONAL, plan.id(), plan.revision(), input.day(), plan.name() + " · " + day.title(),
                    day.exercises().stream().map(exercise -> new PlannedExercise(UUID.randomUUID(),
                        exercise.catalogId() == null ? "personal:" + exercise.id() : "catalog:" + exercise.catalogId(),
                        exercise.catalogId(), exercise.name(), Measurement.valueOf(exercise.effectiveMeasurement().name()),
                        exercise.notes(), exercise.sets().stream().map(series -> new Target(SetType.valueOf(series.type().name()),
                            1, series.minReps(), series.maxReps(), series.durationSeconds(), series.loadKg(),
                            series.restSeconds(), series.rir(), series.rpe())).toList())).toList());
            }
            case ASSIGNED -> {
                if (input.routineId() == null || input.routineId() > Integer.MAX_VALUE || input.day() != null)
                    throw invalid("Selecciona una rutina asignada válida.");
                int id = input.routineId().intValue();
                var plan = assigned.workout(slug, id);
                var exercises = new ArrayList<PlannedExercise>();
                for (int page = 0; ; page++) {
                    var result = assigned.exercises(slug, id, page, 100);
                    result.items().forEach(exercise -> exercises.add(new PlannedExercise(UUID.randomUUID(),
                        "assigned:" + exercise.id(), null, exercise.nombre(), Measurement.REPS,
                        exercise.instrucciones() == null ? "" : exercise.instrucciones(),
                        List.of(new Target(SetType.WORKING, exercise.series(), exercise.repeticiones(), exercise.repeticiones(),
                                           null, null, exercise.descansoSegundos(), null, null)))));
                    if (exercises.size() >= result.total() || result.items().isEmpty()) break;
                }
                if (exercises.size() > 200) throw invalid("La rutina supera el máximo de 200 ejercicios por sesión.");
                yield new Snapshot(Source.ASSIGNED, (long) id, null, null, plan.nombre(), List.copyOf(exercises));
            }
        };
    }

    private static Journal initialJournal(Snapshot snapshot) {
        return new Journal(snapshot.exercises().stream().map(exercise -> {
            var sets = new ArrayList<ActualSet>();
            for (var target : exercise.sets()) {
                for (int i = 0; i < Math.min(target.count(), 200); i++) {
                    sets.add(new ActualSet(UUID.randomUUID(), target.type(), false, null, null, null, null, null));
                }
            }
            String notes = snapshot.source() == Source.ASSIGNED ? "" : exercise.notes();
            return new Entry(exercise.id(), exercise.catalogId(), exercise.name(), exercise.measurement(), notes, sets);
        }).toList(), "", "");
    }

    private void validateJournal(Scope owner, Journal before, Journal proposed) {
        var existing = new HashMap<UUID, Entry>();
        before.exercises().forEach(entry -> existing.put(entry.id(), entry));
        var ids = new HashSet<UUID>();
        var sets = new HashSet<UUID>();
        var verifiedCatalog = new HashSet<Long>();
        for (var entry : proposed.exercises()) {
            if (!ids.add(entry.id()) || entry.sets().stream().anyMatch(set -> !sets.add(set.id()))) {
                throw invalid("Los identificadores de ejercicios y series deben ser únicos en la sesión.");
            }
            var original = existing.get(entry.id());
            if (original == null) {
                if (entry.catalogId() != null && verifiedCatalog.add(entry.catalogId())) catalog.catalogEntry(owner.tenant(), entry.catalogId());
            } else if (!Objects.equals(original.catalogId(), entry.catalogId()) || original.measurement() != entry.measurement()
                       || !original.name().equals(entry.name())) {
                throw invalid("Usa un ejercicio nuevo para sustituir el anterior.");
            }
        }
    }

    private void indexHistory(Scope owner, long session, Snapshot plan, Journal journal, Instant now) {
        for (int position = 0; position < journal.exercises().size(); position++) {
            var exercise = journal.exercises().get(position);
            var completed = exercise.sets().stream().filter(ActualSet::completed).toList();
            if (!completed.isEmpty()) store.index(owner, session, position, exerciseKey(plan, exercise), now, completed);
        }
    }

    static String exerciseKey(Snapshot plan, Entry exercise) {
        if (exercise.catalogId() != null) return "catalog:" + exercise.catalogId();
        return plan.exercises().stream().filter(item -> item.id().equals(exercise.id()))
            .map(PlannedExercise::exerciseKey).findFirst()
            .orElseGet(() -> "manual:" + digest(exercise.name().strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT)
                                              + ":" + exercise.measurement()));
    }

    static Status transition(Status before, Action action) {
        return switch (action) {
            case SAVE -> before;
            case PAUSE -> {
                if (before != Status.ACTIVE) throw conflict("La sesión no está en marcha.");
                yield Status.PAUSED;
            }
            case RESUME -> {
                if (before != Status.PAUSED) throw conflict("La sesión no está en pausa.");
                yield Status.ACTIVE;
            }
            case FINISH -> Status.FINISHED;
            case END_EARLY -> Status.ENDED_EARLY;
            case CANCEL -> Status.CANCELLED;
        };
    }

    private Stored load(Scope owner, long id, boolean lock) {
        return store.session(owner, id, lock).orElseThrow(ActiveWorkoutSessions::missing);
    }

    private Scope scope(String slug, boolean write) {
        var gym = write ? tenants.resolveForWrite(slug) : tenants.resolve(slug);
        long identity = ActiveTenantResolver.requirePrincipal().identityId();
        if (gym.role() != TenantMembership.Role.MEMBER || identities.findById(identity)
                .map(GlobalIdentity::getPlatformRole).orElse(null) == GlobalIdentity.PlatformRole.SUPER_ADMIN) {
            throw new AccessDeniedException("Requiere una membresía de socio");
        }
        return new Scope(gym.id(), identity);
    }

    private String fingerprint(String operation, long id, Object input) {
        return digest(operation + ":" + id + ":" + json.writeValueAsString(input));
    }

    private static String digest(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Entrenamiento no disponible.");
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }

    private static ResponseStatusException conflict(String detail) {
        return new ResponseStatusException(HttpStatus.CONFLICT, detail);
    }
}
