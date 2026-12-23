CREATE TABLE coaches (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    train_id    BIGINT      NOT NULL,
    coach_no    VARCHAR(16) NOT NULL,
    class_code  VARCHAR(8)  NOT NULL,
    seat_count  INT         NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_coaches_train_no UNIQUE (train_id, coach_no),
    CONSTRAINT fk_coaches_train FOREIGN KEY (train_id) REFERENCES trains (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE seats (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    coach_id    BIGINT      NOT NULL,
    seat_no     INT         NOT NULL,
    berth_type  VARCHAR(8)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_seats_coach_no UNIQUE (coach_id, seat_no),
    CONSTRAINT fk_seats_coach FOREIGN KEY (coach_id) REFERENCES coaches (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
