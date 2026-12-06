package com.proyecto.fitpro.tenant;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.Serializable;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;

@Service
class PlatformMfa {
    static final String SESSION_ATTRIBUTE = "RITUNEX_PLATFORM_MFA";
    private static final long TTL_SECONDS = 900;
    record Status(boolean administrator, boolean configured, boolean verified) {}
    private record Proof(long identity, long version, Instant until) implements Serializable {}

    private final NamedParameterJdbcTemplate jdbc;
    private final HttpServletRequest currentRequest;
    private final Map<String, String> seeds;

    PlatformMfa(NamedParameterJdbcTemplate jdbc, HttpServletRequest currentRequest, ObjectMapper json,
                @Value("${fortiva.platform.totp.seeds:}") String config) {
        this.jdbc = jdbc;
        this.currentRequest = currentRequest;
        try {
            this.seeds = config.isBlank() ? Map.of() : Map.copyOf(json.readValue(config, new TypeReference<Map<String, String>>() {}));
            for (String seed : seeds.values()) {
                if (Base64.getDecoder().decode(seed).length < 20) throw new IllegalArgumentException();
            }
        } catch (Exception e) {
            throw new IllegalStateException("Configuración de MFA de plataforma inválida");
        }
    }

    Status status(HttpServletRequest request) {
        var principal = ActiveTenantResolver.requirePrincipal();
        String email = email(principal, false);
        return new Status(email != null, email != null && seeds.containsKey(email),
            email != null && validProof(principal, request));
    }

    void requireVerified(GlobalIdentityPrincipal principal) {
        if (!validProof(principal, currentRequest)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Completa la verificación MFA de plataforma");
        }
    }

    @Transactional
    public void verify(String code, HttpServletRequest request) {
        var principal = ActiveTenantResolver.requirePrincipal();
        String email = email(principal, true);
        String encoded = email == null ? null : seeds.get(email);
        if (encoded == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "MFA no disponible para esta cuenta");
        long now = Instant.now().getEpochSecond() / 30;
        byte[] secret = Base64.getDecoder().decode(encoded);
        long accepted = -1;
        for (long step = now - 1; step <= now + 1; step++) {
            if (MessageDigest.isEqual(code.getBytes(StandardCharsets.US_ASCII),
                code(secret, step).getBytes(StandardCharsets.US_ASCII))) accepted = step;
        }
        if (accepted < 0) throw invalid();
        var args = new MapSqlParameterSource("id", principal.identityId()).addValue("step", accepted);
        jdbc.update("INSERT INTO platform_totp_replay(identity_id,last_step) VALUES(:id,-1) ON DUPLICATE KEY UPDATE identity_id=identity_id",args);
        if (jdbc.update("UPDATE platform_totp_replay SET last_step=:step WHERE identity_id=:id AND last_step<:step",args) != 1)
            throw invalid();
        var proof = new Proof(principal.identityId(), principal.credentialVersion(), Instant.now().plusSeconds(TTL_SECONDS));
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
            new org.springframework.transaction.support.TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    request.changeSessionId();
                    request.getSession().setAttribute(SESSION_ATTRIBUTE, proof);
                }
            });
    }

    private String email(GlobalIdentityPrincipal principal, boolean lock) {
        return jdbc.queryForList("""
            SELECT email FROM global_identity WHERE id=:id AND credential_version=:version
                AND status='ACTIVE' AND platform_role='SUPER_ADMIN'
            """ + (lock ? " FOR UPDATE" : ""), new MapSqlParameterSource("id", principal.identityId())
                .addValue("version", principal.credentialVersion()), String.class).stream().findFirst().orElse(null);
    }

    private static boolean validProof(GlobalIdentityPrincipal principal, HttpServletRequest request) {
        var session = request.getSession(false);
        return session != null && session.getAttribute(SESSION_ATTRIBUTE) instanceof Proof p
            && p.identity() == principal.identityId() && p.version() == principal.credentialVersion()
            && Instant.now().isBefore(p.until());
    }

    static String code(byte[] secret, long step) {
        try {
            var mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret, "HmacSHA1"));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            int offset = hash[hash.length - 1] & 15;
            int truncated = ByteBuffer.wrap(hash, offset, 4).getInt() & 0x7fffffff;
            return String.format(Locale.ROOT, "%06d", truncated % 1_000_000);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Código MFA inválido o ya utilizado");
    }
}
