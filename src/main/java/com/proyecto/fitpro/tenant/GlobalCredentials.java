package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Service
class GlobalCredentials {

    private final GlobalIdentityRepository identities;
    private final PasswordEncoder encoder;
    private final String dummyHash;

    GlobalCredentials(GlobalIdentityRepository identities, PasswordEncoder encoder) {
        this.identities = identities;
        this.encoder = encoder;
        dummyHash = encoder.encode(UUID.randomUUID().toString());
    }

    @Transactional(readOnly = true)
    public GlobalIdentityPrincipal authenticate(String email, String password) {
        GlobalIdentity identity = identities.findByEmail(GlobalIdentity.normalizeEmail(email)).orElse(null);
        boolean matches = matches(password, identity == null ? null : identity.passwordHash());
        if (!matches || identity == null || identity.getStatus() != GlobalIdentity.Status.ACTIVE) {
            throw new BadCredentialsException("Credenciales no válidas");
        }
        return principal(identity);
    }

    boolean matches(String password, String hash) {
        return usableLength(password) && encoder.matches(password, hash == null ? dummyHash : hash) && hash != null;
    }

    String encodeNewPassword(String password) {
        if (!usableLength(password) || password.codePointCount(0, password.length()) < 12 || password.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "La contraseña debe tener al menos 12 caracteres y como máximo 72 bytes");
        }
        return encoder.encode(password);
    }

    boolean isCurrent(GlobalIdentityPrincipal principal) {
        return identities.existsByIdAndStatusAndCredentialVersion(
            principal.identityId(), GlobalIdentity.Status.ACTIVE, principal.credentialVersion());
    }

    static GlobalIdentityPrincipal principal(GlobalIdentity identity) {
        return new GlobalIdentityPrincipal(identity.getId(), identity.getCredentialVersion());
    }

    private static boolean usableLength(String password) {
        return password != null && password.length() <= 72 && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
