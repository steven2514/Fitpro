package com.proyecto.fitpro.tenant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

final class OperationalProfileDtos {

    private OperationalProfileDtos() {}

    record NewClient(@NotBlank @Email @Size(max = 254) String email, @NotNull @Valid ClientDetails profile) {}

    record NewTrainer(@NotBlank @Email @Size(max = 254) String email, @NotNull @Valid TrainerDetails profile) {}

    record ClientDetails(
        @NotBlank @Size(max = 50) String nombre,
        @NotBlank @Size(max = 50) String apellido,
        @Size(max = 30) String documento,
        @Size(max = 20) String telefono,
        @Size(max = 100) String direccion
    ) {}

    record TrainerDetails(
        @NotBlank @Size(max = 50) String nombre,
        @Size(max = 50) String especialidad,
        @Size(max = 50) String horario,
        @Size(max = 20) String telefono
    ) {}

    record ClientSummary(int id, String nombre, String apellido, LocalDate fechaRegistro,
                         TenantMembership.Status estadoMembresia) {}

    record TrainerSummary(int id, String nombre, String especialidad, TenantMembership.Status estadoMembresia) {}

    record StudentSummary(int id, String nombre, String apellido) {}

    record UpcomingClass(LocalDate fecha, ClassDtos.Scheduled clase) {}

    record TrainerDashboard(LocalDate fechaLocal, long alumnos, long clases, long inscripciones,
                            long rutinas, List<UpcomingClass> proximas) {}

    record MemberProfile(String nombre, String apellido, String email, String telefono, LocalDate fechaRegistro,
                         TenantMembership.Status estadoMembresia) {}

    record MemberSubscription(int id, String plan, String beneficios, String beneficiosContratados,
                              boolean beneficiosRegistrados, boolean incluyeClases, LocalDate fechaFin,
                              long diasRestantes, boolean proximaAVencer) {}

    record MemberDashboard(String nombre, MemberSubscription suscripcion, List<UpcomingClass> proximas) {}

    record ClientProfile(int id, long identityId, String email, String nombre, String apellido,
                         String documento, String telefono, String direccion, LocalDate fechaRegistro,
                         TenantMembership.Status estadoMembresia) {}

    record TrainerProfile(int id, long identityId, String email, String nombre, String especialidad,
                          String horario, String telefono, TenantMembership.Status estadoMembresia) {}

    record ResultPage<T>(List<T> items, int page, int size, long total) {}
}
