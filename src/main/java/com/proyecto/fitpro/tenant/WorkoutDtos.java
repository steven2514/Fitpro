package com.proyecto.fitpro.tenant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

final class WorkoutDtos {

    private WorkoutDtos() {}

    record NewWorkout(@NotNull @Positive Integer clienteId, @Positive Integer entrenadorId,
                      @NotNull @Valid WorkoutDetails rutina) {}

    record WorkoutDetails(@NotBlank @Size(max = 50) String nombre, @Size(max = 100) String objetivo,
                          @Size(max = 50) String nivel) {}

    record Workout(int id, int clienteId, Integer entrenadorId, String nombre, String objetivo, String nivel) {}

    record ExerciseDetails(@NotBlank @Size(max = 100) String nombre, @NotNull @Positive @Max(1000) Integer series,
                           @NotNull @Positive @Max(10000) Integer repeticiones,
                           @NotNull @PositiveOrZero @Max(86400) Integer descansoSegundos,
                           @Size(max = 4000) String instrucciones) {}

    record Exercise(int id, int rutinaId, String nombre, int series, int repeticiones, int descansoSegundos,
                    String instrucciones) {}
}
