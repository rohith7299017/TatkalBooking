-- The hot tables. Accessed with JdbcTemplate and explicit SQL, not JPA.

-- One row per seat, per leg, per run. Leg k = the stretch from stop k to stop k+1.
CREATE TABLE seat_inventory (
    train_run_id    BIGINT      NOT NULL,
    seat_id         BIGINT      NOT NULL,
    leg_idx         INT         NOT NULL,
    class_code      VARCHAR(10) NOT NULL,   -- denormalised so availability queries need no joins
    status          VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE',
    booking_id      BIGINT      NULL,
    hold_expires_at DATETIME    NULL,
    PRIMARY KEY (train_run_id, seat_id, leg_idx),
    CONSTRAINT fk_inv_run  FOREIGN KEY (train_run_id) REFERENCES train_runs (id),
    CONSTRAINT fk_inv_seat FOREIGN KEY (seat_id)      REFERENCES seats (id),
    CONSTRAINT chk_inv_status CHECK (status IN ('AVAILABLE', 'HELD', 'BOOKED')),
    CONSTRAINT chk_inv_leg    CHECK (leg_idx >= 1),
    -- AVAILABLE rows own no booking and have no expiry; every other status needs a booking.
    CONSTRAINT chk_inv_state CHECK (
        (status = 'AVAILABLE' AND booking_id IS NULL AND hold_expires_at IS NULL)
        OR (status <> 'AVAILABLE' AND booking_id IS NOT NULL)
    ),
    -- Availability counts and candidate-seat search.
    INDEX idx_inv_availability (train_run_id, class_code, status, leg_idx),
    -- Confirm / release find all rows of one booking.
    INDEX idx_inv_booking (booking_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- One row per booking: the ledger of what was promised. booking_id as the
-- primary key makes it unique (idempotency) and fast to look up.
CREATE TABLE seat_holds (
    booking_id      BIGINT      NOT NULL,
    train_run_id    BIGINT      NOT NULL,
    class_code      VARCHAR(10) NOT NULL,
    from_stop_seq   INT         NOT NULL,
    to_stop_seq     INT         NOT NULL,
    seat_count      INT         NOT NULL,
    status          VARCHAR(20) NOT NULL,
    hold_expires_at DATETIME    NOT NULL,
    created_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (booking_id),
    CONSTRAINT fk_holds_run FOREIGN KEY (train_run_id) REFERENCES train_runs (id),
    CONSTRAINT chk_holds_status   CHECK (status IN ('HELD', 'CONFIRMED', 'RELEASED', 'EXPIRED')),
    CONSTRAINT chk_holds_segment  CHECK (from_stop_seq < to_stop_seq),
    CONSTRAINT chk_holds_count    CHECK (seat_count BETWEEN 1 AND 4),
    -- The expiry sweeper scans HELD rows by deadline every 5 seconds.
    INDEX idx_holds_status_expiry (status, hold_expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;