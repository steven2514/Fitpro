package com.proyecto.fitpro.tenant;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.DayOfWeek;
import java.time.LocalTime;

final class ClassDtos {

    private ClassDtos() {}

    record Details(@NotBlank @Size(max = 50) String nombre, @Size(max = 2000) String descripcion,
                   @NotNull @Positive Integer capacidad, @NotNull DayOfWeek diaSemana, @NotNull LocalTime hora,
                   @NotNull @Positive @Max(1440) Integer duracionMinutos, @Positive Integer entrenadorId) {}

    record Scheduled(int id, String nombre, String descripcion, int capacidad, DayOfWeek diaSemana, LocalTime hora,
                     int duracionMinutos, Integer entrenadorId, String entrenador, int inscritos, int cuposDisponibles) {}

    record Register(@NotNull @Positive Integer clienteId) {}
    record Participant(int clienteId, String nombre, String apellido) {}
    record OwnEnrollment(boolean inscrito, boolean elegible) {}
}
