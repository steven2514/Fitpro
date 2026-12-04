package com.proyecto.fitpro.tenant;

import java.io.Serializable;
import java.security.Principal;

/** Identidad verificada por el servidor y versión de sus credenciales al autenticar. */
public record GlobalIdentityPrincipal(long identityId, long credentialVersion) implements Principal, Serializable {

    public GlobalIdentityPrincipal {
        if (identityId <= 0 || credentialVersion < 0) {
            throw new IllegalArgumentException("Identificador o versión de identidad no válidos");
        }
    }

    public GlobalIdentityPrincipal(long identityId) {
        this(identityId, 0);
    }

    @Override
    public String getName() {
        return Long.toString(identityId);
    }
}
