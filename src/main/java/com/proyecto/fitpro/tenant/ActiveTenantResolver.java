package com.proyecto.fitpro.tenant;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;

@Service
public class ActiveTenantResolver {

    public record ActiveTenant(long id, String slug, ZoneId timeZone, TenantMembership.Role role) {}

    private final TenantMembershipRepository memberships;

    ActiveTenantResolver(TenantMembershipRepository memberships) {
        this.memberships = memberships;
    }

    @Transactional(readOnly = true)
    public ActiveTenant resolve(String requestedSlug) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken
                || !(auth.getPrincipal() instanceof GlobalIdentityPrincipal principal)
                || !Tenant.validSlug(requestedSlug)) {
            throw denied();
        }

        TenantMembership membership = memberships.findAuthorizedMembership(
            principal.identityId(), requestedSlug, GlobalIdentity.Status.ACTIVE,
            Tenant.Status.ACTIVE, TenantMembership.Status.ACTIVE
        ).orElseThrow(ActiveTenantResolver::denied);
        Tenant gym = membership.getTenant();
        return new ActiveTenant(gym.getId(), gym.getSlug(), ZoneId.of(gym.getTimeZone()), membership.getRole());
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Acceso al gimnasio denegado");
    }
}
