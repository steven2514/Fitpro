package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

final class ReportDtos {

    static final int EXPIRY_NOTICE_DAYS = 5;

    private ReportDtos() {}

    enum ExportType { DASHBOARD, GROWTH, PLANS, CLASSES, SUBSCRIPTIONS }
    enum NoticeStatus { PENDING, SENDING, SENT, UNCONFIRMED, DISCARDED }
    enum ClassOrder { POPULARITY, OCCUPANCY }
    record SubscriptionStats(long vigentes, long proximas, long vencidas, long canceladas) {}
    record PlanContracts(int planId, String nombre, long contratos, BigDecimal importeContratadoCop) {}
    record Contracts(Period periodo, SubscriptionStats estados, OperationalProfileDtos.ResultPage<PlanContracts> planes) {}
    record Notice(long id, LocalDate vencimiento, NoticeStatus estado, LocalDateTime creadoUtc,
                  LocalDateTime finalizadoUtc) {}

    record Period(LocalDate desde, LocalDate hastaExclusivo) {

        static Period resolve(LocalDate from, LocalDate until, LocalDate today) {
            if (from == null && until == null) {
                return new Period(today.minusMonths(6), today.plusDays(1));
            }
            if (from == null || until == null || from.getYear() < 1000 || until.isAfter(today.plusDays(1))
                    || !from.isBefore(until) || ChronoUnit.DAYS.between(from, until) > 366) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El periodo debe abarcar de 1 a 366 días");
            }
            return new Period(from, until);
        }
    }

    record Dashboard(LocalDate fechaLocal, String zonaHoraria, Period periodo, long sociosActivos,
                     long entrenadoresActivos, long suscripcionesVigentes, long vencimientosProximos,
                     long clases, long inscritos, long capacidad, BigDecimal ocupacionPorcentaje,
                     BigDecimal importeContratadoCop) {}

    record Growth(Period periodo, List<MonthlyGrowth> meses) {}
    record MonthlyGrowth(String mes, long sociosRegistrados) {}
    record PlanStats(int planId, String plan, boolean activo, long suscripcionesVigentes) {}
    record ClassStats(int claseId, String clase, String diaSemana, String hora, int capacidad, long inscritos,
                      BigDecimal ocupacionPorcentaje) {}
}
