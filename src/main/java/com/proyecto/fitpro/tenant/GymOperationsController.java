package com.proyecto.fitpro.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.OperationsDtos.*;

@RestController
@RequestMapping("/api/v1")
class GymOperationsController {
    private final GlobalSessions sessions;
    private final GymOperations operations;

    GymOperationsController(GlobalSessions sessions, GymOperations operations) {
        this.sessions = sessions;
        this.operations = operations;
    }

    @GetMapping("/payments")
    ResultPage<Payment> payments(HttpServletRequest request, @RequestParam(required = false) Integer clientId,
            @RequestParam(required = false) Method method, @RequestParam(required = false) PaymentStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page) {
        return operations.payments(gym(request), clientId, method, status, from, to, page);
    }

    @PostMapping("/payments")
    Payment pay(HttpServletRequest request, @Valid @RequestBody NewPayment body) {
        return operations.pay(gym(request), body);
    }

    @PostMapping("/payments/{id}/void")
    Payment voidPayment(HttpServletRequest request, @PathVariable long id, @Valid @RequestBody Reason body) {
        return operations.voidPayment(gym(request), id, body.reason());
    }

    @GetMapping(value = "/payments/{id}/receipt", produces = "text/plain;charset=UTF-8")
    ResponseEntity<String> receipt(HttpServletRequest request, @PathVariable long id) {
        Payment payment = operations.payment(gym(request), id);
        return download("comprobante-" + id + ".txt", """
            RITUNEX | Comprobante de registro manual de pago
            Registro: %s
            Suscripción: %s
            Socio: %s
            Importe: %s COP
            Fecha de recepción: %s
            Método: %s
            Estado: %s
            """.formatted(payment.id(), payment.subscriptionId(), oneLine(payment.member()), payment.amount(),
                payment.receivedOn(), payment.method(), payment.status()), "text/plain;charset=UTF-8");
    }

    @GetMapping("/payments/summary")
    Ledger ledger(HttpServletRequest request,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return operations.ledger(gym(request), from, to);
    }

    @GetMapping("/payments/subscriptions/{id}/balance")
    Balance balance(HttpServletRequest request, @PathVariable int id) {
        return operations.balance(gym(request), id);
    }

    @GetMapping(value = "/payments/export", produces = "text/csv;charset=UTF-8")
    ResponseEntity<String> export(HttpServletRequest request,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        var row = operations.ledger(gym(request), from, to);
        return download("ritunex-pagos.csv", "desde,hastaExclusivo,importeContratado,recibidoEnPeriodo,abonosACohorte,saldoCohorte\r\n"
            + "%s,%s,%s,%s,%s,%s\r\n".formatted(row.from(), row.toExclusive(), row.contracted(), row.received(),
                row.collectedOnContracts(), row.outstanding()), "text/csv;charset=UTF-8");
    }

    @GetMapping("/attendance")
    ResultPage<Attendance> attendance(HttpServletRequest request, @RequestParam(required = false) Integer clientId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page) {
        return operations.attendance(gym(request), clientId, from, to, page);
    }

    @GetMapping("/attendance/summary")
    AttendanceSummary attendanceSummary(HttpServletRequest request) {
        return operations.attendanceSummary(gym(request));
    }

    @PostMapping("/attendance/check-ins")
    Attendance checkIn(HttpServletRequest request, @Valid @RequestBody CheckIn body) {
        return operations.checkIn(gym(request), body);
    }

    @PostMapping("/attendance/{id}/checkout")
    Attendance exit(HttpServletRequest request, @PathVariable long id) {
        return operations.exit(gym(request), id);
    }

    @PostMapping("/attendance/{id}/void")
    Attendance voidAttendance(HttpServletRequest request, @PathVariable long id, @Valid @RequestBody Reason body) {
        return operations.voidAttendance(gym(request), id, body.reason());
    }

    @PostMapping("/attendance/tokens")
    Token issue(HttpServletRequest request, @Valid @RequestBody IssueToken body) {
        return operations.issue(gym(request), body.clientId());
    }

    @PostMapping("/attendance/redeem")
    Attendance redeem(HttpServletRequest request, @Valid @RequestBody RedeemToken body) {
        return operations.redeem(gym(request), body.token());
    }

    @PostMapping("/attendance/reconcile")
    Attendance reconcile(HttpServletRequest request, @Valid @RequestBody RedeemToken body) {
        return operations.reconcile(gym(request), body.token());
    }

    private String gym(HttpServletRequest request) {
        var slug = sessions.selectedGym(request);
        if (slug == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Selecciona un gimnasio primero");
        return slug;
    }

    private static ResponseEntity<String> download(String name, String body, String mediaType) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
            .header(HttpHeaders.CONTENT_TYPE, mediaType).body(body);
    }

    private static String oneLine(String text) { return text.replaceAll("[\\p{Cntrl}]", " "); }
}
