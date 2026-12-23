package com.tatkal.inventory.inventory.repository;

import com.tatkal.inventory.inventory.service.InventoryDtos;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

/**
 * Explicit JdbcTemplate repository for seat_inventory and seat_holds (no JPA entities).
 */
@Repository
public class InventoryJdbcRepository {

    public record SeatHoldRow(
            Long bookingId,
            Long trainRunId,
            String classCode,
            int fromStopSeq,
            int toStopSeq,
            int seatCount,
            String status,
            Instant holdExpiresAt) {
    }

    private static final int BATCH_SIZE = 500;

    private final JdbcTemplate jdbcTemplate;

    public InventoryJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public int batchInsertInventory(Long trainRunId, List<InventoryDtos.SeatGenerationSpec> seats, int maxStopSeq) {
        if (seats.isEmpty() || maxStopSeq < 2) {
            return 0;
        }
        int legCount = maxStopSeq - 1;
        List<Object[]> batch = new ArrayList<>(Math.min(seats.size() * legCount, BATCH_SIZE));
        int inserted = 0;

        String sql = """
                INSERT IGNORE INTO seat_inventory
                    (train_run_id, seat_id, leg_idx, class_code, status, booking_id, hold_expires_at)
                VALUES (?, ?, ?, ?, 'AVAILABLE', NULL, NULL)
                """;

        for (InventoryDtos.SeatGenerationSpec seat : seats) {
            for (int legIdx = 1; legIdx <= legCount; legIdx++) {
                batch.add(new Object[]{trainRunId, seat.seatId(), legIdx, seat.classCode()});
                if (batch.size() == BATCH_SIZE) {
                    inserted += sumUpdated(jdbcTemplate.batchUpdate(sql, batch));
                    batch.clear();
                }
            }
        }
        if (!batch.isEmpty()) {
            inserted += sumUpdated(jdbcTemplate.batchUpdate(sql, batch));
        }
        return inserted;
    }

    public int countAvailableSeats(Long trainRunId, String classCode, int fromStopSeq, int toStopSeq) {
        int legCount = toStopSeq - fromStopSeq;
        if (legCount <= 0) {
            return 0;
        }
        // Uses idx_seat_inv_avail (train_run_id, class_code, status, leg_idx).
        String sql = """
                SELECT COUNT(*) FROM (
                    SELECT seat_id
                    FROM seat_inventory
                    WHERE train_run_id = ?
                      AND class_code = ?
                      AND status = 'AVAILABLE'
                      AND leg_idx >= ?
                      AND leg_idx < ?
                    GROUP BY seat_id
                    HAVING COUNT(*) = ?
                ) avail
                """;
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class,
                trainRunId, classCode, fromStopSeq, toStopSeq, legCount);
        return count == null ? 0 : count;
    }

    public Set<Long> findAvailableSeatIds(Long trainRunId, String classCode, int fromStopSeq, int toStopSeq) {
        int legCount = toStopSeq - fromStopSeq;
        if (legCount <= 0) {
            return Set.of();
        }
        String sql = """
                SELECT seat_id
                FROM seat_inventory
                WHERE train_run_id = ?
                  AND class_code = ?
                  AND status = 'AVAILABLE'
                  AND leg_idx >= ?
                  AND leg_idx < ?
                GROUP BY seat_id
                HAVING COUNT(*) = ?
                """;
        return new HashSet<>(jdbcTemplate.queryForList(sql, Long.class,
                trainRunId, classCode, fromStopSeq, toStopSeq, legCount));
    }

    public Optional<SeatHoldRow> findHold(Long bookingId) {
        String sql = """
                SELECT booking_id, train_run_id, class_code, from_stop_seq, to_stop_seq,
                       seat_count, status, hold_expires_at
                FROM seat_holds
                WHERE booking_id = ?
                """;
        List<SeatHoldRow> rows = jdbcTemplate.query(sql, (rs, rowNum) -> {
            Timestamp ts = rs.getTimestamp("hold_expires_at");
            return new SeatHoldRow(
                    rs.getLong("booking_id"),
                    rs.getLong("train_run_id"),
                    rs.getString("class_code"),
                    rs.getInt("from_stop_seq"),
                    rs.getInt("to_stop_seq"),
                    rs.getInt("seat_count"),
                    rs.getString("status"),
                    ts == null ? null : ts.toInstant());
        }, bookingId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    public Instant insertHold(Long bookingId, Long trainRunId, String classCode,
                              int fromStopSeq, int toStopSeq, int seatCount, int holdSeconds) {
        String sql = """
                INSERT INTO seat_holds
                    (booking_id, train_run_id, class_code, from_stop_seq, to_stop_seq,
                     seat_count, status, hold_expires_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 'HELD', DATE_ADD(NOW(), INTERVAL ? SECOND), NOW(), NOW())
                """;
        jdbcTemplate.update(sql, bookingId, trainRunId, classCode, fromStopSeq, toStopSeq, seatCount, holdSeconds);
        return findHold(bookingId).map(SeatHoldRow::holdExpiresAt).orElse(null);
    }

    public List<InventoryDtos.AllocatedSeat> findSeatsByBookingId(Long bookingId) {
        String sql = """
                SELECT DISTINCT s.id AS seat_id, c.coach_no, s.seat_no, s.berth_type
                FROM seat_inventory si
                JOIN seats s ON si.seat_id = s.id
                JOIN coaches c ON s.coach_id = c.id
                WHERE si.booking_id = ?
                ORDER BY s.id
                """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> new InventoryDtos.AllocatedSeat(
                rs.getLong("seat_id"),
                rs.getString("coach_no"),
                rs.getInt("seat_no"),
                rs.getString("berth_type")), bookingId);
    }

    /**
     * Conditional confirm makes confirm and expiry mutually exclusive via MySQL's clock.
     */
    public int markHoldConfirmedIfLive(Long bookingId) {
        return jdbcTemplate.update("""
                UPDATE seat_holds
                SET status = 'CONFIRMED', updated_at = NOW()
                WHERE booking_id = ?
                  AND status = 'HELD'
                  AND hold_expires_at > NOW()
                """, bookingId);
    }

    public int markSeatsBooked(Long bookingId) {
        return jdbcTemplate.update("""
                UPDATE seat_inventory
                SET status = 'BOOKED', hold_expires_at = NULL
                WHERE booking_id = ? AND status = 'HELD'
                """, bookingId);
    }

    public int markHoldReleasedIfActive(Long bookingId) {
        return jdbcTemplate.update("""
                UPDATE seat_holds
                SET status = 'RELEASED', updated_at = NOW()
                WHERE booking_id = ? AND status IN ('HELD', 'CONFIRMED')
                """, bookingId);
    }

    public int freeSeatsForBooking(Long bookingId) {
        return jdbcTemplate.update("""
                UPDATE seat_inventory
                SET status = 'AVAILABLE', booking_id = NULL, hold_expires_at = NULL
                WHERE booking_id = ?
                """, bookingId);
    }

    public List<Long> findExpiredHoldIdsForUpdate(int limit) {
        return jdbcTemplate.queryForList("""
                SELECT booking_id
                FROM seat_holds
                WHERE status = 'HELD' AND hold_expires_at < NOW()
                ORDER BY hold_expires_at
                LIMIT ?
                FOR UPDATE SKIP LOCKED
                """, Long.class, limit);
    }

    public int markHoldExpiredIfStillStale(Long bookingId) {
        return jdbcTemplate.update("""
                UPDATE seat_holds
                SET status = 'EXPIRED', updated_at = NOW()
                WHERE booking_id = ? AND status = 'HELD' AND hold_expires_at < NOW()
                """, bookingId);
    }

    public int freeHeldSeatsForBooking(Long bookingId) {
        return jdbcTemplate.update("""
                UPDATE seat_inventory
                SET status = 'AVAILABLE', booking_id = NULL, hold_expires_at = NULL
                WHERE booking_id = ? AND status = 'HELD'
                """, bookingId);
    }

    public InventoryDtos.HoldCounts getCounts(Long trainRunId, String classCode) {
        Long activeHolds = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM seat_holds WHERE train_run_id = ? AND class_code = ? AND status = 'HELD'",
                Long.class, trainRunId, classCode);
        Long bookedSeats = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT seat_id) FROM seat_inventory WHERE train_run_id = ? AND class_code = ? AND status = 'BOOKED'",
                Long.class, trainRunId, classCode);
        return new InventoryDtos.HoldCounts(
                activeHolds == null ? 0L : activeHolds,
                bookedSeats == null ? 0L : bookedSeats);
    }

    public void resetAll() {
        jdbcTemplate.update(
                "UPDATE seat_inventory SET status = 'AVAILABLE', booking_id = NULL, hold_expires_at = NULL WHERE status <> 'AVAILABLE'");
        jdbcTemplate.update("DELETE FROM seat_holds");
    }

    private static int sumUpdated(int[] counts) {
        int sum = 0;
        for (int c : counts) {
            if (c > 0) {
                sum += c;
            }
        }
        return sum;
    }
}
