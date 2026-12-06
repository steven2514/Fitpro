package com.proyecto.fitpro.tenant;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

final class PlanSubscriptionDtos {

    private PlanSubscriptionDtos() {}

    public enum Status { ACTIVA, CANCELADA, VENCIDA }

    public enum FilterStatus { VIGENTE, PROXIMA, CANCELADA, VENCIDA }

    record Filters(boolean currentOnly, Integer planId, FilterStatus status, LocalDate from, LocalDate to) {}

    record PlanDetails(@NotBlank @Size(max = 50) String nombre, @Size(max = 255) String descripcion,
                       @NotNull @PositiveOrZero Integer precioContrato, @NotNull @Positive @Max(3650) Integer duracionDias,
                       @Size(max = 4000) String beneficios, Boolean incluyeClases, Boolean destacado) {
        PlanDetails {
            incluyeClases = Boolean.TRUE.equals(incluyeClases);
            destacado = Boolean.TRUE.equals(destacado);
        }
    }

    record PlanView(int id, String nombre, String descripcion, int precioContrato, int duracionDias,
                    String beneficios, boolean incluyeClases, boolean destacado, boolean activo, String moneda) {}

    record Contract(@NotNull @Positive Integer clienteId, @NotNull @Positive Integer planId) {}
    record ChangePlan(@NotNull @Positive Integer planId) {}
    record Renew(@NotNull LocalDate fechaFinEsperada) {}

    record SubscriptionView(int id, int clienteId, int planId, String plan, LocalDate fechaInicio, LocalDate fechaFin,
                            Status estado, long importeContratado, boolean incluyeClases, String moneda, String socio,
                            boolean vigente, boolean proximaAVencer, String beneficiosContratados,
                            boolean beneficiosRegistrados) {}
}
