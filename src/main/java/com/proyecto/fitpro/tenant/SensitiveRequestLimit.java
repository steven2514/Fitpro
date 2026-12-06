package com.proyecto.fitpro.tenant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;

@Service
class SensitiveRequestLimit {
    private final JdbcTemplate jdbc;
    SensitiveRequestLimit(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public boolean allow(String operation, String client, int maximum) {
        long bucket = Instant.now().getEpochSecond() / 60;
        byte[] key = fingerprint(client);
        jdbc.update("""
            INSERT INTO api_request_limit(operation,bucket,client_key,hits) VALUES(?,?,?,1)
            ON DUPLICATE KEY UPDATE hits=LEAST(hits+1,?)
            """, operation, bucket, key, maximum + 1);
        int hits = jdbc.queryForObject("""
            SELECT hits FROM api_request_limit WHERE operation=? AND bucket=? AND client_key=?
            """, Integer.class, operation, bucket, key);
        return hits <= maximum;
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT10M")
    void purge() {
        jdbc.update("DELETE FROM api_request_limit WHERE bucket<? LIMIT 10000", Instant.now().getEpochSecond() / 60 - 30);
    }

    private static byte[] fingerprint(String client) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(client.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
