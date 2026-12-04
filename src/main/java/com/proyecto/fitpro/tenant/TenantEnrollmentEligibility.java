package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class TenantEnrollmentEligibility {

    void requireVerified(long tenantId, int clientId) {
        // Las suscripciones históricas no acreditan el derecho a clases en un gimnasio.
        throw new ResponseStatusException(HttpStatus.CONFLICT,
            "No se puede verificar una suscripción con acceso a clases en este gimnasio");
    }
}
