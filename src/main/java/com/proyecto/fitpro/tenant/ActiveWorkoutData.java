package com.proyecto.fitpro.tenant;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class ActiveWorkoutData {
    private ActiveWorkoutData() {}

    enum Source { PERSONAL, ASSIGNED, FREE }
    enum Status {
        ACTIVE, PAUSED, FINISHED, ENDED_EARLY, CANCELLED;
        boolean open() { return this == ACTIVE || this == PAUSED; }
        boolean finished() { return this == FINISHED || this == ENDED_EARLY; }
    }
    enum Action { SAVE, PAUSE, RESUME, FINISH, END_EARLY, CANCEL }
    enum Measurement { REPS, DURATION }
    enum SetType { WARMUP, WORKING }

    record Start(@NotNull UUID requestKey, @NotNull Source source, @Positive Long routineId,
                 @Min(0) @Max(6) Integer day) {}
    record Command(@NotNull UUID requestKey, @Positive int revision, @NotNull Action action,
                   @Valid Journal journal) {}
    record Snapshot(Source source, Long routineId, Integer sourceRevision, Integer day, String title,
                    List<PlannedExercise> exercises) {}
    record PlannedExercise(UUID id, String exerciseKey, Long catalogId, String name, Measurement measurement,
                           String notes, List<Target> sets) {}
    record Target(SetType type, int count, Integer minReps, Integer maxReps, Integer durationSeconds,
                  BigDecimal loadKg, int restSeconds, Integer rir, BigDecimal rpe) {}
    record Journal(@NotNull @Size(max = 200) List<@NotNull @Valid Entry> exercises,
                   @NotNull @Size(max = 2000) String notes,
                   @NotNull @Size(max = 2000) String symptoms) {}
    record Entry(@NotNull UUID id, @Positive Long catalogId,
                 @NotBlank @Size(max = 150) String name, @NotNull Measurement measurement,
                 @NotNull @Size(max = 1000) String notes, @NotNull @Size(max = 200)
                 List<@NotNull @Valid ActualSet> sets) {
        @JsonIgnore
        @AssertTrue(message = "Los resultados de la serie deben corresponder a la medida del ejercicio")
        public boolean isMeasurementValid() {
            return sets == null || sets.stream().filter(java.util.Objects::nonNull).allMatch(set ->
                measurement == Measurement.DURATION
                    ? set.reps() == null && (!set.completed() || set.durationSeconds() != null)
                    : set.durationSeconds() == null && (!set.completed() || set.reps() != null));
        }
    }
    record ActualSet(@NotNull UUID id, @NotNull SetType type, boolean completed,
                     @Min(1) @Max(10000) Integer reps, @Min(1) @Max(86400) Integer durationSeconds,
                     @DecimalMin("0") @DecimalMax("9999") @Digits(integer = 4, fraction = 2) BigDecimal loadKg,
                     @Min(0) @Max(10) Integer rir,
                     @DecimalMin("1") @DecimalMax("10") @Digits(integer = 2, fraction = 1) BigDecimal rpe) {}
    record Previous(Instant endedAt, List<List<ActualSet>> occurrences) {}
    record Summary(int exercises, int warmups, int workingSets, int warmupReps, int workingReps,
                   BigDecimal warmupVolume, BigDecimal workingVolume) {
        static Summary from(Journal journal) {
            int exercises = 0, warmups = 0, working = 0, warmupReps = 0, workingReps = 0;
            BigDecimal warmupVolume = BigDecimal.ZERO, workingVolume = BigDecimal.ZERO;
            for (var exercise : journal.exercises()) {
                if (exercise.sets().stream().anyMatch(ActualSet::completed)) exercises++;
                for (var set : exercise.sets()) {
                    if (!set.completed()) continue;
                    int reps = exercise.measurement() == Measurement.REPS && set.reps() != null ? set.reps() : 0;
                    BigDecimal volume = set.loadKg() == null ? BigDecimal.ZERO : set.loadKg().multiply(BigDecimal.valueOf(reps));
                    if (set.type() == SetType.WARMUP) {
                        warmups++;
                        warmupReps += reps;
                        warmupVolume = warmupVolume.add(volume);
                    } else {
                        working++;
                        workingReps += reps;
                        workingVolume = workingVolume.add(volume);
                    }
                }
            }
            return new Summary(exercises, warmups, working, warmupReps, workingReps, warmupVolume, workingVolume);
        }
    }
    record View(long id, Status status, int revision, Instant startedAt, Instant endedAt, Instant asOf,
                long totalMillis, long effectiveMillis, Snapshot planned, Journal journal, Summary summary) {}
    record Listing(long id, Status status, String title, Instant startedAt, Instant endedAt) {}
    record Stored(long id, Status status, int revision, Instant startedAt, Instant runningSince,
                  Instant endedAt, long bankedMillis, Snapshot planned, Journal journal) {
        long effective(Instant now) { return bankedMillis + elapsed(runningSince, now); }
        View view(Instant now) {
            Instant until = endedAt == null ? now : endedAt;
            return new View(id, status, revision, startedAt, endedAt, now, elapsed(startedAt, until),
                effective(until), planned, journal, status.finished() ? Summary.from(journal) : null);
        }
    }
    private static long elapsed(Instant since, Instant until) {
        return since == null ? 0 : Math.max(0, Duration.between(since, until).toMillis());
    }
}
