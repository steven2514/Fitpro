package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

@Component
class TenantEnrollmentEligibility {

    private final PlanSubscriptionStore subscriptions;

    TenantEnrollmentEligibility(PlanSubscriptionStore subscriptions) {
        this.subscriptions = subscriptions;
    }

    boolean qualifies(long tenantId, int clientId, LocalDate today) {
        return subscriptions.qualifiesForClasses(tenantId, clientId, today);
    }

    // El llamador mantiene bloqueada en modo compartido la fila del cliente durante el alta.
    void requireVerified(long tenantId, int clientId, LocalDate today) {
        if (!qualifies(tenantId, clientId, today)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Se necesita una suscripción vigente con acceso a clases en este gimnasio");
        }
    }
}
