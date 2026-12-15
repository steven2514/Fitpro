package com.proyecto.fitpro.tenant;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

record PersonalWorkoutPlan(
    @NotBlank @Size(max = 100) String name,
    @NotNull Method method,
    @Positive Integer revision,
    @NotNull @Size(min = 7, max = 7) List<@NotNull @Valid Day> days
) {
    enum Method { HEAVY_DUTY, HYPERTROPHY, STRENGTH, CUSTOM }
    enum DayType { TRAINING, RECOVERY, REST }
    enum SetType { WARMUP, WORKING }
    enum Measurement { REPS, DURATION }

    record Day(@NotBlank @Size(max = 60) String title, @NotNull DayType type,
               @NotNull @Size(max = 30) List<@NotNull @Valid Exercise> exercises) {
        @JsonIgnore
        @AssertTrue(message = "Solo los días de entrenamiento pueden contener ejercicios")
        public boolean isScheduleValid() {
            return type == DayType.TRAINING || exercises == null || exercises.isEmpty();
        }
    }

    record Exercise(UUID id, @Positive Long catalogId, @NotBlank @Size(max = 150) String name,
                    @NotNull @Size(max = 1000) String notes, Measurement measurement,
                    @NotNull @Size(min = 1, max = 20) List<@NotNull @Valid Series> sets) {
        Exercise withId(UUID stableId) {
            return new Exercise(stableId, catalogId, name, notes, effectiveMeasurement(), sets);
        }

        Measurement effectiveMeasurement() {
            return measurement == null ? Measurement.REPS : measurement;
        }

        @JsonIgnore
        @AssertTrue(message = "Las series deben corresponder a la medida del ejercicio")
        public boolean isMeasurementValid() {
            return sets == null || sets.stream().filter(java.util.Objects::nonNull).allMatch(series ->
                effectiveMeasurement() == Measurement.DURATION
                    ? series.durationSeconds() != null && series.minReps() == null && series.maxReps() == null
                    : series.durationSeconds() == null && series.minReps() != null && series.maxReps() != null
                        && series.maxReps() >= series.minReps());
        }
    }

    record Series(@NotNull SetType type, @Min(1) @Max(200) Integer minReps, @Min(1) @Max(200) Integer maxReps,
                  @Min(1) @Max(3600) Integer durationSeconds,
                  @DecimalMin("0") @DecimalMax("9999") @Digits(integer = 4, fraction = 2) BigDecimal loadKg,
                  @Min(0) @Max(3600) int restSeconds, @Min(0) @Max(10) Integer rir,
                  @DecimalMin("1") @DecimalMax("10") @Digits(integer = 2, fraction = 1) BigDecimal rpe) {}
}
