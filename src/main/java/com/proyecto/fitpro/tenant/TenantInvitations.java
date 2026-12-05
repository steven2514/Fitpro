package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class TenantInvitations {

    private record Invitation(long tenantId, long issuedBy, String email, TenantMembership.Role role) {}

    private final ActiveTenantResolver resolver;
    private final JdbcTemplate jdbc;
    private final GlobalIdentityRepository identities;
    private final TenantRepository tenants;
    private final TenantMembershipRepository memberships;
    private final GlobalCredentials credentials;
    private final AuthMail mail;

    TenantInvitations(ActiveTenantResolver resolver, JdbcTemplate jdbc, GlobalIdentityRepository identities,
                      TenantRepository tenants, TenantMembershipRepository memberships, GlobalCredentials credentials,
                      AuthMail mail) {
        this.resolver = resolver;
        this.jdbc = jdbc;
        this.identities = identities;
        this.tenants = tenants;
        this.memberships = memberships;
        this.credentials = credentials;
        this.mail = mail;
    }

    @Transactional
    public void issue(String slug, String email, TenantMembership.Role role) {
        ActiveTenantResolver.ActiveTenant gym = resolver.resolve(slug);
        if (!canInvite(gym.role()) || (role != TenantMembership.Role.TRAINER && role != TenantMembership.Role.MEMBER)) {
            throw new AccessDeniedException("No se puede conceder ese rol");
        }

        long issuer = ActiveTenantResolver.requirePrincipal().identityId();
        String targetEmail = GlobalIdentity.normalizeEmail(email);
        String token = AuthToken.generate();
        jdbc.update("""
            INSERT INTO tenant_invitation (token_hash, tenant_id, issued_by, email, role, expires_at)
            VALUES (?, ?, ?, ?, ?, DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 24 HOUR))
            """, AuthToken.hash(token), gym.id(), issuer, targetEmail, role.name());
        mail.afterCommit(targetEmail, "RITUNEX · Invitación a un gimnasio",
            "Introduce este código de un solo uso en la opción «Tengo un código de invitación» de RITUNEX para aceptar la invitación a " + gym.slug()
                + ". Caduca en 24 horas.\n\n" + token);
    }

    @Transactional
    public void accept(String token, String password) {
        String hash = AuthToken.hash(token);
        Invitation invitation = jdbc.query("""
            SELECT tenant_id, issued_by, email, role FROM tenant_invitation
            WHERE token_hash = ? AND consumed_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
            FOR UPDATE
            """, (rs, row) -> new Invitation(rs.getLong("tenant_id"), rs.getLong("issued_by"),
                    rs.getString("email"), TenantMembership.Role.valueOf(rs.getString("role"))), hash)
            .stream().findFirst().orElseThrow(AuthToken::invalid);
        verifyIssuer(invitation);

        GlobalIdentity identity = identities.lockByEmail(invitation.email()).orElse(null);
        GlobalIdentityPrincipal principal = ActiveTenantResolver.currentPrincipal();
        if (identity == null) {
            if (principal != null) {
                throw new AccessDeniedException("La invitación corresponde a otra cuenta");
            }
            identity = new GlobalIdentity(invitation.email());
            identity.replacePasswordHash(credentials.encodeNewPassword(password));
            identities.saveAndFlush(identity);
        } else if (principal == null || principal.identityId() != identity.getId()
                || principal.credentialVersion() != identity.getCredentialVersion()
                || identity.getStatus() != GlobalIdentity.Status.ACTIVE) {
            throw new AccessDeniedException("Autentícate con la cuenta destinataria de la invitación");
        }

        if (memberships.existsByIdentity_IdAndTenant_Id(identity.getId(), invitation.tenantId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya existe una membresía para este gimnasio");
        }
        int updated = jdbc.update("""
            UPDATE tenant_invitation SET consumed_at = UTC_TIMESTAMP(6)
            WHERE token_hash = ? AND consumed_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
            """, hash);
        if (updated != 1) {
            throw AuthToken.invalid();
        }
        memberships.save(new TenantMembership(identity, tenants.getReferenceById(invitation.tenantId()),
            invitation.role(), TenantMembership.Status.ACTIVE));
    }

    private void verifyIssuer(Invitation invitation) {
        boolean valid = !jdbc.queryForList("""
            SELECT membership.id
            FROM tenant_membership membership
            JOIN global_identity account ON account.id = membership.identity_id
            JOIN tenant gym ON gym.id = membership.tenant_id
            WHERE membership.tenant_id = ? AND membership.identity_id = ?
              AND membership.status = 'ACTIVE' AND membership.role IN ('GYM_OWNER', 'GYM_ADMIN')
              AND account.status = 'ACTIVE' AND gym.status = 'ACTIVE'
            FOR SHARE
            """, Long.class, invitation.tenantId(), invitation.issuedBy()).isEmpty();
        if (!valid) {
            throw AuthToken.invalid();
        }
    }

    private boolean canInvite(TenantMembership.Role role) {
        return role == TenantMembership.Role.GYM_OWNER || role == TenantMembership.Role.GYM_ADMIN;
    }
}
