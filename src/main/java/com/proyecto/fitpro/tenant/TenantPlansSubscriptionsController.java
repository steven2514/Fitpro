package com.proyecto.fitpro.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.PlanSubscriptionDtos.*;

@RestController
@RequestMapping("/api/v1")
class TenantPlansSubscriptionsController {

    private final GlobalSessions sessions;
    private final TenantPlansSubscriptions plans;

    TenantPlansSubscriptionsController(GlobalSessions sessions, TenantPlansSubscriptions plans) {
        this.sessions = sessions;
        this.plans = plans;
    }

    @GetMapping("/plans")
    ResultPage<PlanView> plans(HttpServletRequest request, @RequestParam(defaultValue = "false") boolean soloActivos,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return plans.plans(gym(request), soloActivos, page, size);
    }

    @GetMapping("/plans/{id}")
    PlanView plan(HttpServletRequest request, @PathVariable int id) {
        return plans.plan(gym(request), id);
    }

    @PostMapping("/plans")
    @ResponseStatus(HttpStatus.CREATED)
    PlanView createPlan(HttpServletRequest request, @Valid @RequestBody PlanDetails input) {
        return plans.createPlan(gym(request), input);
    }

    @PutMapping("/plans/{id}")
    PlanView updatePlan(HttpServletRequest request, @PathVariable int id, @Valid @RequestBody PlanDetails input) {
        return plans.updatePlan(gym(request), id, input);
    }

    @PostMapping("/plans/{id}/deactivate")
    PlanView deactivate(HttpServletRequest request, @PathVariable int id) {
        return plans.deactivatePlan(gym(request), id);
    }

    @GetMapping("/subscriptions")
    ResultPage<SubscriptionView> subscriptions(HttpServletRequest request, @RequestParam(required = false) Integer clienteId,
                                               @RequestParam(defaultValue = "false") boolean vigente,
                                               @RequestParam(required = false) Integer planId,
                                               @RequestParam(required = false) FilterStatus estado,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate venceDesde,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate venceHasta,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        return plans.subscriptions(gym(request), clienteId, new Filters(vigente, planId, estado, venceDesde, venceHasta), page, size);
    }

    @GetMapping("/subscriptions/{id}")
    SubscriptionView subscription(HttpServletRequest request, @PathVariable int id) {
        return plans.subscription(gym(request), id);
    }

    @PostMapping("/subscriptions")
    @ResponseStatus(HttpStatus.CREATED)
    SubscriptionView contract(HttpServletRequest request, @Valid @RequestBody Contract input) {
        return plans.contract(gym(request), input);
    }

    @PostMapping("/subscriptions/{id}/renew")
    SubscriptionView renew(HttpServletRequest request, @PathVariable int id, @Valid @RequestBody Renew input) {
        return plans.renew(gym(request), id, input);
    }

    @PostMapping("/subscriptions/{id}/change")
    @ResponseStatus(HttpStatus.CREATED)
    SubscriptionView change(HttpServletRequest request, @PathVariable int id, @Valid @RequestBody ChangePlan input) {
        return plans.change(gym(request), id, input);
    }

    @PostMapping("/subscriptions/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(HttpServletRequest request, @PathVariable int id) {
        plans.cancel(gym(request), id);
    }

    private String gym(HttpServletRequest request) {
        String slug = sessions.selectedGym(request);
        if (slug == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Selecciona un gimnasio primero");
        }
        return slug;
    }
}
