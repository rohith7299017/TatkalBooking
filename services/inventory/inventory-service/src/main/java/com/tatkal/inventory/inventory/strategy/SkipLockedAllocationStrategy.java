package com.tatkal.inventory.inventory.strategy;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Contention-friendly strategy using SELECT ... FOR UPDATE SKIP LOCKED.
 * Concurrent transactions immediately skip seat-leg rows locked by another booking.
 */
@Component
public class SkipLockedAllocationStrategy extends AbstractSqlAllocationStrategy {

    public static final String NAME = "SKIP_LOCKED";

    public SkipLockedAllocationStrategy(JdbcTemplate jdbcTemplate) {
        super(jdbcTemplate);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    protected String lockClause() {
        return "FOR UPDATE SKIP LOCKED";
    }
}
