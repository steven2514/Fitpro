package com.proyecto.fitpro.tenant;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;

record PersonalWorkoutPlan(
    @NotBlank @Size(max = 100) String name,
    @NotNull Method method,
    @Positive Integer revision,
    @NotNull @Size(min = 7, max = 7) List<@NotNull @Valid Day> days
) {
    enum Method { HEAVY_DUTY, HYPERTROPHY, STRENGTH, CUSTOM }
    enum DayType { TRAINING, RECOVERY, REST }
    enum SetType { WARMUP, WORKING }

    record Day(@NotBlank @Size(max = 60) String title, @NotNull DayType type,
               @NotNull @Size(max = 30) List<@NotNull @Valid Exercise> exercises) {
        @JsonIgnore
        @AssertTrue(message = "Solo los días de entrenamiento pueden contener ejercicios")
        public boolean isScheduleValid() {
            return type == DayType.TRAINING || exercises == null || exercises.isEmpty();
        }
    }

    record Exercise(@NotBlank @Size(max = 150) String name, @NotNull @Size(max = 1000) String notes,
                    @NotNull @Size(min = 1, max = 20) List<@NotNull @Valid Series> sets) {}

    record Series(@NotNull SetType type, @Min(1) @Max(200) int minReps, @Min(1) @Max(200) int maxReps,
                  @DecimalMin("0") @DecimalMax("9999") @Digits(integer = 4, fraction = 2) BigDecimal loadKg,
                  @Min(0) @Max(3600) int restSeconds, @Min(0) @Max(10) Integer rir,
                  @DecimalMin("1") @DecimalMax("10") @Digits(integer = 2, fraction = 1) BigDecimal rpe) {
        @JsonIgnore
        @AssertTrue(message = "El máximo de repeticiones debe ser igual o mayor al mínimo")
        public boolean isRangeValid() { return maxReps >= minReps; }
    }
}
