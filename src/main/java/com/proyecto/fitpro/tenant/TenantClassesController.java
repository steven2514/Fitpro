package com.proyecto.fitpro.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.DayOfWeek;

import static com.proyecto.fitpro.tenant.ClassDtos.*;
import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;

@RestController
@RequestMapping("/api/v1/classes")
class TenantClassesController {

    private final GlobalSessions sessions;
    private final TenantClasses classes;

    TenantClassesController(GlobalSessions sessions, TenantClasses classes) {
        this.sessions = sessions;
        this.classes = classes;
    }

    @GetMapping
    ResultPage<Scheduled> list(HttpServletRequest request,
                              @RequestParam(defaultValue = "") String q,
                              @RequestParam(required = false) DayOfWeek diaSemana,
                              @RequestParam(defaultValue = "false") boolean disponibles,
                              @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return classes.list(gym(request), q, diaSemana, disponibles, page, size);
    }

    @GetMapping("/{id}")
    Scheduled detail(HttpServletRequest request, @PathVariable int id) {
        return classes.detail(gym(request), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Scheduled create(HttpServletRequest request, @Valid @RequestBody Details details) {
        return classes.create(gym(request), details);
    }

    @PutMapping("/{id}")
    Scheduled update(HttpServletRequest request, @PathVariable int id, @Valid @RequestBody Details details) {
        return classes.update(gym(request), id, details);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(HttpServletRequest request, @PathVariable int id) {
        classes.delete(gym(request), id);
    }

    @GetMapping("/{id}/enrollments")
    ResultPage<Participant> participants(HttpServletRequest request, @PathVariable int id,
                                       @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return classes.participants(gym(request), id, page, size);
    }

    @PostMapping("/{id}/enrollments")
    @ResponseStatus(HttpStatus.CREATED)
    void enrollClient(HttpServletRequest request, @PathVariable int id, @Valid @RequestBody Register input) {
        classes.enrollClient(gym(request), id, input.clienteId());
    }

    @DeleteMapping("/{id}/enrollments/{clientId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancelClient(HttpServletRequest request, @PathVariable int id, @PathVariable int clientId) {
        classes.cancelClient(gym(request), id, clientId);
    }

    @GetMapping("/{id}/enrollment")
    OwnEnrollment ownEnrollment(HttpServletRequest request, @PathVariable int id) {
        return classes.ownEnrollment(gym(request), id);
    }

    @PostMapping("/{id}/enrollment")
    @ResponseStatus(HttpStatus.CREATED)
    void enrollSelf(HttpServletRequest request, @PathVariable int id) {
        classes.enrollSelf(gym(request), id);
    }

    @DeleteMapping("/{id}/enrollment")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancelSelf(HttpServletRequest request, @PathVariable int id) {
        classes.cancelSelf(gym(request), id);
    }

    private String gym(HttpServletRequest request) {
        String slug = sessions.selectedGym(request);
        if (slug == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Selecciona un gimnasio primero");
        }
        return slug;
    }
}
