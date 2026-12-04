package com.proyecto.fitpro.tenant;

import java.security.Principal;

/** Represents an identity already verified by a trusted authentication provider. */
public record GlobalIdentityPrincipal(long identityId) implements Principal {

    public GlobalIdentityPrincipal {
        if (identityId <= 0) {
            throw new IllegalArgumentException("Identificador de identidad no válido");
        }
    }

    @Override
    public String getName() {
        return Long.toString(identityId);
    }
}
