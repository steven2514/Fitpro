package com.proyecto.fitpro.tenant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GlobalPasswordRecovery {

    private final GlobalIdentityRepository identities;
    private final JdbcTemplate jdbc;
    private final GlobalCredentials credentials;
    private final AuthMail mail;

    GlobalPasswordRecovery(GlobalIdentityRepository identities, JdbcTemplate jdbc, GlobalCredentials credentials,
                           AuthMail mail) {
        this.identities = identities;
        this.jdbc = jdbc;
        this.credentials = credentials;
        this.mail = mail;
    }

    @Async
    @Transactional
    public void request(String email) {
        identities.lockByEmail(GlobalIdentity.normalizeEmail(email))
            .filter(this::isActive)
            .ifPresent(this::sendReset);
    }

    @Transactional
    public void reset(String token, String password) {
        String hash = AuthToken.hash(token);
        long identityId = jdbc.query("""
            SELECT identity_id FROM global_password_reset
            WHERE token_hash = ? AND consumed_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
            """, (rs, row) -> rs.getLong(1), hash).stream().findFirst().orElseThrow(AuthToken::invalid);
        String passwordHash = credentials.encodeNewPassword(password);
        GlobalIdentity identity = identities.lockById(identityId).filter(this::isActive).orElseThrow(AuthToken::invalid);
        int updated = jdbc.update("""
            UPDATE global_password_reset SET consumed_at = UTC_TIMESTAMP(6)
            WHERE token_hash = ? AND consumed_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
            """, hash);
        if (updated != 1) {
            throw AuthToken.invalid();
        }
        identity.replacePasswordHash(passwordHash);
    }

    private void sendReset(GlobalIdentity identity) {
        String token = AuthToken.generate();
        jdbc.update("""
            UPDATE global_password_reset SET consumed_at = UTC_TIMESTAMP(6)
            WHERE identity_id = ? AND consumed_at IS NULL
            """, identity.getId());
        jdbc.update("""
            INSERT INTO global_password_reset (token_hash, identity_id, expires_at)
            VALUES (?, ?, DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 30 MINUTE))
            """, AuthToken.hash(token), identity.getId());
        mail.afterCommit(identity.getEmail(), "RITUNEX · Restablece tu contraseña",
            "Introduce este código de un solo uso en la pantalla de recuperación de RITUNEX. Caduca en 30 minutos.\n\n" + token);
    }

    private boolean isActive(GlobalIdentity identity) {
        return identity.getStatus() == GlobalIdentity.Status.ACTIVE;
    }
}
