package com.tatkal.inventory.inventory.strategy;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Pessimistic row-lock strategy using SELECT ... FOR UPDATE.
 * Concurrent transactions wait on locked seat-leg rows instead of skipping them.
 */
@Component
public class BlockingLockAllocationStrategy extends AbstractSqlAllocationStrategy {

    public static final String NAME = "BLOCKING_LOCK";

    public BlockingLockAllocationStrategy(JdbcTemplate jdbcTemplate) {
        super(jdbcTemplate);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    protected String lockClause() {
        return "FOR UPDATE";
    }
}
