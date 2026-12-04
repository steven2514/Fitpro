package com.proyecto.fitpro.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

import static com.proyecto.fitpro.tenant.NutritionProgressDtos.*;
import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;

@RestController
@RequestMapping("/api/v1")
class TenantNutritionProgressController {

    private final GlobalSessions sessions;
    private final TenantNutritionProgress wellness;

    TenantNutritionProgressController(GlobalSessions sessions, TenantNutritionProgress wellness) {
        this.sessions = sessions;
        this.wellness = wellness;
    }

    @GetMapping("/nutrition")
    ResultPage<Recommendation> recommendations(HttpServletRequest request, @RequestParam(required = false) Integer clienteId,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        return wellness.recommendations(gym(request), clienteId, page, size);
    }

    @GetMapping("/nutrition/{id}")
    Recommendation recommendation(HttpServletRequest request, @PathVariable int id) {
        return wellness.recommendation(gym(request), id);
    }

    @PostMapping("/nutrition")
    @ResponseStatus(HttpStatus.CREATED)
    Recommendation create(HttpServletRequest request, @Valid @RequestBody NewRecommendation input) {
        return wellness.createRecommendation(gym(request), input);
    }

    @PutMapping("/nutrition/{id}")
    Recommendation update(HttpServletRequest request, @PathVariable int id, @Valid @RequestBody RecommendationDetails input) {
        return wellness.updateRecommendation(gym(request), id, input);
    }

    @DeleteMapping("/nutrition/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(HttpServletRequest request, @PathVariable int id) {
        wellness.deleteRecommendation(gym(request), id);
    }

    @GetMapping("/progress/measurements")
    ResultPage<Measurement> measurements(HttpServletRequest request, @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        return wellness.measurements(gym(request), page, size);
    }

    @PutMapping("/progress/measurements/{date}")
    Measurement measure(HttpServletRequest request, @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                        @Valid @RequestBody MeasurementDetails input) {
        return wellness.recordMeasurement(gym(request), date, input);
    }

    @GetMapping("/progress/clients/{clientId}")
    ResultPage<Measurement> sharedMeasurements(HttpServletRequest request, @PathVariable int clientId,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        return wellness.clientMeasurements(gym(request), clientId, page, size);
    }

    @GetMapping("/progress/access")
    ResultPage<GrantedAccess> grants(HttpServletRequest request, @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size) {
        return wellness.grants(gym(request), page, size);
    }

    @PostMapping("/progress/access")
    @ResponseStatus(HttpStatus.CREATED)
    GrantedAccess grant(HttpServletRequest request, @Valid @RequestBody AccessRequest input) {
        return wellness.grant(gym(request), input);
    }

    @DeleteMapping("/progress/access/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(HttpServletRequest request, @PathVariable long id) {
        wellness.revoke(gym(request), id);
    }

    private String gym(HttpServletRequest request) {
        String slug = sessions.selectedGym(request);
        if (slug == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Selecciona un gimnasio primero");
        }
        return slug;
    }
}
