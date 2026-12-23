CREATE TABLE seat_inventory (
    train_run_id     BIGINT      NOT NULL,
    seat_id          BIGINT      NOT NULL,
    leg_idx          INT         NOT NULL,
    class_code       VARCHAR(8)  NOT NULL,
    status           VARCHAR(16) NOT NULL DEFAULT 'AVAILABLE',
    booking_id       BIGINT      NULL,
    hold_expires_at  DATETIME    NULL,
    PRIMARY KEY (train_run_id, seat_id, leg_idx),
    INDEX idx_seat_inv_avail (train_run_id, class_code, status, leg_idx),
    INDEX idx_seat_inv_booking (booking_id),
    CONSTRAINT fk_seat_inv_run FOREIGN KEY (train_run_id) REFERENCES train_runs (id) ON DELETE CASCADE,
    CONSTRAINT fk_seat_inv_seat FOREIGN KEY (seat_id) REFERENCES seats (id) ON DELETE CASCADE,
    CONSTRAINT chk_seat_inv_status_enum CHECK (status IN ('AVAILABLE', 'HELD', 'BOOKED')),
    CONSTRAINT chk_seat_inv_consistency CHECK (
        (status = 'AVAILABLE' AND booking_id IS NULL AND hold_expires_at IS NULL)
        OR (status IN ('HELD', 'BOOKED') AND booking_id IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE seat_holds (
    booking_id       BIGINT      NOT NULL,
    train_run_id     BIGINT      NOT NULL,
    class_code       VARCHAR(8)  NOT NULL,
    from_stop_seq    INT         NOT NULL,
    to_stop_seq      INT         NOT NULL,
    seat_count       INT         NOT NULL,
    status           VARCHAR(16) NOT NULL,
    hold_expires_at  DATETIME    NOT NULL,
    created_at       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (booking_id),
    INDEX idx_seat_holds_expiry (status, hold_expires_at),
    INDEX idx_seat_holds_run_class_status (train_run_id, class_code, status),
    CONSTRAINT fk_seat_holds_run FOREIGN KEY (train_run_id) REFERENCES train_runs (id) ON DELETE CASCADE,
    CONSTRAINT chk_seat_holds_status CHECK (status IN ('HELD', 'CONFIRMED', 'RELEASED', 'EXPIRED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
