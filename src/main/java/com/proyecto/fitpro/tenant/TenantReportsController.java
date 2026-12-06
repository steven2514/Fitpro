package com.proyecto.fitpro.tenant;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Locale;
import java.util.StringJoiner;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.ReportDtos.*;
import static org.springframework.format.annotation.DateTimeFormat.ISO.DATE;

@RestController
@RequestMapping("/api/v1/reports")
class TenantReportsController {

    private final GlobalSessions sessions;
    private final TenantReports reports;

    TenantReportsController(GlobalSessions sessions, TenantReports reports) {
        this.sessions = sessions;
        this.reports = reports;
    }

    @GetMapping("/dashboard")
    Dashboard dashboard(HttpServletRequest request,
                        @RequestParam(required = false) @DateTimeFormat(iso = DATE) LocalDate desde,
                        @RequestParam(required = false) @DateTimeFormat(iso = DATE) LocalDate hasta) {
        return reports.dashboard(gym(request), desde, hasta);
    }

    @GetMapping("/growth")
    Growth growth(HttpServletRequest request,
                  @RequestParam(required = false) @DateTimeFormat(iso = DATE) LocalDate desde,
                  @RequestParam(required = false) @DateTimeFormat(iso = DATE) LocalDate hasta) {
        return reports.growth(gym(request), desde, hasta);
    }

    @GetMapping("/plans")
    ResultPage<PlanStats> plans(HttpServletRequest request, @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return reports.plans(gym(request), page, size);
    }

    @GetMapping("/classes")
    ResultPage<ClassStats> classes(HttpServletRequest request, @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size,
                                  @RequestParam(required = false) ClassOrder orden) {
        return reports.classes(gym(request), page, size, orden);
    }

    @GetMapping("/subscriptions")
    Contracts contracts(HttpServletRequest request,
                        @RequestParam(required = false) @DateTimeFormat(iso = DATE) LocalDate desde,
                        @RequestParam(required = false) @DateTimeFormat(iso = DATE) LocalDate hasta,
                        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return reports.contracts(gym(request), desde, hasta, page, size);
    }

    @GetMapping("/notices")
    ResultPage<Notice> notices(HttpServletRequest request, @RequestParam(required = false) NoticeStatus estado,
                              @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return reports.notices(gym(request), estado, page, size);
    }

    @GetMapping("/export")
    ResponseEntity<String> export(HttpServletRequest request, @RequestParam ExportType tipo,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DATE) LocalDate desde,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DATE) LocalDate hasta,
                                  @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "100") int size,
                                  @RequestParam(required = false) ClassOrder orden) {
        String slug = gym(request);
        String csv = switch (tipo) {
            case DASHBOARD -> dashboardCsv(reports.dashboard(slug, desde, hasta));
            case GROWTH -> growthCsv(reports.growth(slug, desde, hasta));
            case PLANS -> plansCsv(reports.plans(slug, page, size));
            case CLASSES -> classesCsv(reports.classes(slug, page, size, orden));
            case SUBSCRIPTIONS -> contractsCsv(reports.contracts(slug, desde, hasta, page, size));
        };
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"fortiva-"
                + tipo.name().toLowerCase(Locale.ROOT) + ".csv\"")
            .body(csv);
    }

    private static String dashboardCsv(Dashboard data) {
        var csv = new StringBuilder();
        row(csv, "fechaLocal", "zonaHoraria", "desde", "hastaExclusivo", "sociosActivos", "entrenadoresActivos",
            "suscripcionesVigentes", "vencimientosProximos", "clases", "inscritos", "capacidad", "ocupacionPorcentaje",
            "importeContratadoCop");
        row(csv, data.fechaLocal(), data.zonaHoraria(), data.periodo().desde(), data.periodo().hastaExclusivo(),
            data.sociosActivos(), data.entrenadoresActivos(), data.suscripcionesVigentes(), data.vencimientosProximos(),
            data.clases(), data.inscritos(), data.capacidad(), data.ocupacionPorcentaje(), data.importeContratadoCop());
        return csv.toString();
    }

    private static String growthCsv(Growth data) {
        var csv = new StringBuilder();
        row(csv, "mes", "sociosRegistrados");
        data.meses().forEach(item -> row(csv, item.mes(), item.sociosRegistrados()));
        return csv.toString();
    }

    private static String plansCsv(ResultPage<PlanStats> data) {
        var csv = new StringBuilder();
        row(csv, "planId", "plan", "activo", "suscripcionesVigentes");
        data.items().forEach(item -> row(csv, item.planId(), item.plan(), item.activo(), item.suscripcionesVigentes()));
        return csv.toString();
    }

    private static String classesCsv(ResultPage<ClassStats> data) {
        var csv = new StringBuilder();
        row(csv, "claseId", "clase", "diaSemana", "hora", "capacidad", "inscritos", "ocupacionPorcentaje");
        data.items().forEach(item -> row(csv, item.claseId(), item.clase(), item.diaSemana(), item.hora(),
            item.capacidad(), item.inscritos(), item.ocupacionPorcentaje()));
        return csv.toString();
    }

    private static String contractsCsv(Contracts data) {
        var csv = new StringBuilder();
        row(csv, "desde", "hastaExclusivo", "planId", "plan", "contratos", "importeContratadoCop",
            "vigentesAlCorte", "proximasAlCorte", "vencidasAlCorte", "canceladasAlCorte");
        var states = data.estados();
        if (data.planes().items().isEmpty()) {
            row(csv, data.periodo().desde(), data.periodo().hastaExclusivo(), null, null, null, null,
                states.vigentes(), states.proximas(), states.vencidas(), states.canceladas());
        }
        data.planes().items().forEach(item -> row(csv, data.periodo().desde(), data.periodo().hastaExclusivo(),
            item.planId(), item.nombre(), item.contratos(), item.importeContratadoCop(),
            states.vigentes(), states.proximas(), states.vencidas(), states.canceladas()));
        return csv.toString();
    }

    private static void row(StringBuilder csv, Object... values) {
        var cells = new StringJoiner(",");
        for (Object value : values) {
            String text = value == null ? "" : value.toString();
            String leading = text.stripLeading();
            if (value instanceof String && !leading.isEmpty() && "=+-@".indexOf(leading.charAt(0)) >= 0) {
                text = "'" + text;
            }
            cells.add("\"" + text.replace("\"", "\"\"") + "\"");
        }
        csv.append(cells).append("\r\n");
    }

    private String gym(HttpServletRequest request) {
        String slug = sessions.selectedGym(request);
        if (slug == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Selecciona un gimnasio primero");
        }
        return slug;
    }
}
