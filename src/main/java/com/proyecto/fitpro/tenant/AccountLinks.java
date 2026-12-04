package com.proyecto.fitpro.tenant;

import com.proyecto.fitpro.model.Administrador;
import com.proyecto.fitpro.model.Cliente;
import com.proyecto.fitpro.model.Entrenador;
import com.proyecto.fitpro.repository.AdministradorRepository;
import com.proyecto.fitpro.repository.ClienteRepository;
import com.proyecto.fitpro.repository.EntrenadorRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.regex.Pattern;

@Service
class AccountLinks {

    enum LegacySource { CLIENTE, ADMIN, ENTRENADOR }

    private static final String GOOGLE_ISSUER = "https://accounts.google.com";
    private static final Pattern OIDC_SUBJECT = Pattern.compile("[!-~]{1,255}");

    private final JdbcTemplate jdbc;
    private final GlobalIdentityRepository identities;
    private final GlobalCredentials credentials;
    private final ClienteRepository clientes;
    private final AdministradorRepository administradores;
    private final EntrenadorRepository entrenadores;

    AccountLinks(JdbcTemplate jdbc, GlobalIdentityRepository identities, GlobalCredentials credentials,
                 ClienteRepository clientes, AdministradorRepository administradores, EntrenadorRepository entrenadores) {
        this.jdbc = jdbc;
        this.identities = identities;
        this.credentials = credentials;
        this.clientes = clientes;
        this.administradores = administradores;
        this.entrenadores = entrenadores;
    }

    @Transactional
    public void linkLegacy(LegacySource source, int legacyId, String password) {
        long identityId = currentIdentityId();
        String hash = switch (source) {
            case CLIENTE -> clientes.findById(legacyId).map(Cliente::getPassword).orElse(null);
            case ADMIN -> administradores.findById(legacyId).map(Administrador::getPassword).orElse(null);
            case ENTRENADOR -> entrenadores.findById(legacyId).map(Entrenador::getPassword).orElse(null);
        };
        if (!credentials.matches(password, hash)) {
            throw new BadCredentialsException("Credenciales no válidas");
        }

        jdbc.update("""
            INSERT INTO global_legacy_link (source, legacy_id, identity_id, linked_at)
            VALUES (?, ?, ?, UTC_TIMESTAMP(6))
            """, source.name(), legacyId, identityId);
    }

    // Solo para un futuro callback con el ID token y el estado de vinculación ya verificados por Spring Security.
    @Transactional
    public void linkVerifiedGoogle(OidcUser verifiedUser) {
        String subject = googleSubject(verifiedUser);
        jdbc.update("""
            INSERT INTO global_oidc_link (issuer, subject, identity_id, linked_at)
            VALUES (?, ?, ?, UTC_TIMESTAMP(6))
            """, GOOGLE_ISSUER, subject, currentIdentityId());
    }

    @Transactional(readOnly = true)
    public Optional<GlobalIdentityPrincipal> findVerifiedGoogle(OidcUser verifiedUser) {
        return jdbc.query("SELECT identity_id FROM global_oidc_link WHERE issuer = ? AND subject = ?",
                (rs, row) -> rs.getLong(1), GOOGLE_ISSUER, googleSubject(verifiedUser))
            .stream().findFirst().flatMap(identities::findById)
            .filter(identity -> identity.getStatus() == GlobalIdentity.Status.ACTIVE)
            .map(GlobalCredentials::principal);
    }

    private long currentIdentityId() {
        GlobalIdentityPrincipal principal = ActiveTenantResolver.requirePrincipal();
        if (!credentials.isCurrent(principal)) {
            throw new AccessDeniedException("La sesión global ya no está vigente");
        }
        return principal.identityId();
    }

    private String googleSubject(OidcUser user) {
        String subject = user.getSubject();
        if (user.getIssuer() == null || !GOOGLE_ISSUER.equals(user.getIssuer().toExternalForm())
                || subject == null || !OIDC_SUBJECT.matcher(subject).matches()) {
            throw new BadCredentialsException("Identidad OIDC no válida");
        }
        return subject;
    }
}
