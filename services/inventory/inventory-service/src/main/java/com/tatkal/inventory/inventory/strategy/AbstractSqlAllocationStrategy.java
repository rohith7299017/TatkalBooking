package com.tatkal.inventory.inventory.strategy;

import com.tatkal.inventory.inventory.service.InventoryDtos;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;

/**
 * Shared seat-allocation loop implementing Section 10:
 * 1. Find candidate seats without locking (up to seatCount * 10 per round, max 3 rounds).
 * 2. Lock each candidate's leg rows in ascending leg_idx order (deadlock avoidance)
 *    using the subclass's locking clause (FOR UPDATE vs FOR UPDATE SKIP LOCKED).
 * 3. If all legs in range are AVAILABLE, mark them HELD with DB-clock expiry.
 * 4. If seatCount seats cannot be held after 3 rounds, return empty so caller rolls back.
 */
public abstract class AbstractSqlAllocationStrategy implements SeatAllocationStrategy {

    private static final int MAX_ROUNDS = 3;
    private static final int CANDIDATE_MULTIPLIER = 10;

    private final JdbcTemplate jdbcTemplate;

    protected AbstractSqlAllocationStrategy(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    protected abstract String lockClause();

    @Override
    public List<InventoryDtos.AllocatedSeat> allocateSeats(
            Long bookingId,
            Long trainRunId,
            String classCode,
            int fromStopSeq,
            int toStopSeq,
            int seatCount,
            int holdSeconds) {
        int legCount = toStopSeq - fromStopSeq;
        int candidateLimit = seatCount * CANDIDATE_MULTIPLIER;
        Set<Long> triedSeatIds = new HashSet<>();
        List<Long> heldSeatIds = new ArrayList<>(seatCount);

        String lockSql = """
                SELECT leg_idx
                FROM seat_inventory
                WHERE train_run_id = ?
                  AND seat_id = ?
                  AND leg_idx >= ?
                  AND leg_idx < ?
                  AND status = 'AVAILABLE'
                ORDER BY leg_idx
                """ + " " + lockClause();

        String updateSql = """
                UPDATE seat_inventory
                SET status = 'HELD',
                    booking_id = ?,
                    hold_expires_at = DATE_ADD(NOW(), INTERVAL ? SECOND)
                WHERE train_run_id = ?
                  AND seat_id = ?
                  AND leg_idx >= ?
                  AND leg_idx < ?
                  AND status = 'AVAILABLE'
                """;

        for (int round = 0; round < MAX_ROUNDS && heldSeatIds.size() < seatCount; round++) {
            List<Long> candidates = findCandidates(trainRunId, classCode, fromStopSeq, toStopSeq,
                    legCount, candidateLimit, triedSeatIds);
            if (candidates.isEmpty()) {
                break;
            }
            for (Long seatId : candidates) {
                triedSeatIds.add(seatId);
                List<Integer> lockedLegs = jdbcTemplate.queryForList(
                        lockSql, Integer.class, trainRunId, seatId, fromStopSeq, toStopSeq);
                // Only allocate when every requested leg is AVAILABLE under the row lock.
                if (lockedLegs.size() == legCount) {
                    int updated = jdbcTemplate.update(
                            updateSql, bookingId, holdSeconds, trainRunId, seatId, fromStopSeq, toStopSeq);
                    if (updated == legCount) {
                        heldSeatIds.add(seatId);
                        if (heldSeatIds.size() == seatCount) {
                            break;
                        }
                    }
                }
            }
        }

        if (heldSeatIds.size() < seatCount) {
            return List.of();
        }
        return loadSeatDetails(heldSeatIds);
    }

    private List<Long> findCandidates(Long trainRunId,
                                      String classCode,
                                      int fromStopSeq,
                                      int toStopSeq,
                                      int legCount,
                                      int limit,
                                      Set<Long> excludeSeatIds) {
        StringBuilder sql = new StringBuilder("""
                SELECT seat_id
                FROM seat_inventory
                WHERE train_run_id = ?
                  AND class_code = ?
                  AND status = 'AVAILABLE'
                  AND leg_idx >= ?
                  AND leg_idx < ?
                """);
        List<Object> params = new ArrayList<>();
        params.add(trainRunId);
        params.add(classCode);
        params.add(fromStopSeq);
        params.add(toStopSeq);

        if (!excludeSeatIds.isEmpty()) {
            sql.append("  AND seat_id NOT IN (");
            sql.append(String.join(",", Collections.nCopies(excludeSeatIds.size(), "?")));
            sql.append(")\n");
            params.addAll(excludeSeatIds);
        }

        sql.append("""
                GROUP BY seat_id
                HAVING COUNT(*) = ?
                ORDER BY seat_id
                LIMIT ?
                """);
        params.add(legCount);
        params.add(limit);

        return jdbcTemplate.queryForList(sql.toString(), Long.class, params.toArray());
    }

    private List<InventoryDtos.AllocatedSeat> loadSeatDetails(List<Long> seatIds) {
        String placeholders = String.join(",", Collections.nCopies(seatIds.size(), "?"));
        String sql = """
                SELECT s.id AS seat_id, c.coach_no, s.seat_no, s.berth_type
                FROM seats s
                JOIN coaches c ON s.coach_id = c.id
                WHERE s.id IN (%s)
                ORDER BY s.id
                """.formatted(placeholders);
        return jdbcTemplate.query(sql, (rs, rowNum) -> new InventoryDtos.AllocatedSeat(
                rs.getLong("seat_id"),
                rs.getString("coach_no"),
                rs.getInt("seat_no"),
                rs.getString("berth_type")), seatIds.toArray());
    }
}
