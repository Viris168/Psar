package com.psar.user.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneOffset;

@Service
@RequiredArgsConstructor
public class TokenCleanupService {
    private final JdbcTemplate jdbc;

    @Transactional
    public int cleanup(long userId, Instant cutoff) {
        return jdbc.update("delete from refresh_tokens where user_id=? and expires_at <= ?",
                userId, cutoff.atOffset(ZoneOffset.UTC));
    }
}
