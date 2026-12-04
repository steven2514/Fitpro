package com.proyecto.fitpro.tenant;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.List;

@Service
public class ActiveTenantResolver {

    public record ActiveTenant(long id, String slug, ZoneId timeZone, TenantMembership.Role role) {}

    private final TenantMembershipRepository memberships;

    ActiveTenantResolver(TenantMembershipRepository memberships) {
        this.memberships = memberships;
    }

    @Transactional(readOnly = true)
    public ActiveTenant resolve(String requestedSlug) {
        GlobalIdentityPrincipal principal = currentPrincipal();
        if (principal == null || !Tenant.validSlug(requestedSlug)) {
            throw denied();
        }

        return memberships.findAuthorizedMembership(
            principal.identityId(), principal.credentialVersion(), requestedSlug, GlobalIdentity.Status.ACTIVE,
            Tenant.Status.ACTIVE, TenantMembership.Status.ACTIVE
        ).map(ActiveTenantResolver::toActiveTenant).orElseThrow(ActiveTenantResolver::denied);
    }

    // Invocado dentro de la transacción de escritura del módulo que modifica los datos.
    ActiveTenant resolveForWrite(String requestedSlug) {
        GlobalIdentityPrincipal principal = requirePrincipal();
        if (!Tenant.validSlug(requestedSlug)) {
            throw denied();
        }
        return memberships.lockAuthorizedMembership(
            principal.identityId(), principal.credentialVersion(), requestedSlug, GlobalIdentity.Status.ACTIVE,
            Tenant.Status.ACTIVE, TenantMembership.Status.ACTIVE
        ).map(ActiveTenantResolver::toActiveTenant).orElseThrow(ActiveTenantResolver::denied);
    }

    @Transactional(readOnly = true)
    public List<ActiveTenant> availableTenants() {
        GlobalIdentityPrincipal principal = requirePrincipal();
        return memberships.findAvailableMemberships(
            principal.identityId(), principal.credentialVersion(), GlobalIdentity.Status.ACTIVE,
            Tenant.Status.ACTIVE, TenantMembership.Status.ACTIVE
        ).stream().map(ActiveTenantResolver::toActiveTenant).toList();
    }

    static GlobalIdentityPrincipal requirePrincipal() {
        GlobalIdentityPrincipal principal = currentPrincipal();
        if (principal == null) {
            throw denied();
        }
        return principal;
    }

    static GlobalIdentityPrincipal currentPrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken
                || !(auth.getPrincipal() instanceof GlobalIdentityPrincipal principal)) {
            return null;
        }
        return principal;
    }

    private static ActiveTenant toActiveTenant(TenantMembership membership) {
        Tenant gym = membership.getTenant();
        return new ActiveTenant(gym.getId(), gym.getSlug(), ZoneId.of(gym.getTimeZone()), membership.getRole());
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Acceso al gimnasio denegado");
    }
}
