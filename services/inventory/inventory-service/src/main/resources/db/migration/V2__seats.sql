-- Physical layout of each train. Belongs to the TRAIN, not to a date;
-- availability per date lives in seat_inventory.

CREATE TABLE coaches (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    train_id    BIGINT      NOT NULL,
    coach_no    VARCHAR(10) NOT NULL,
    class_code  VARCHAR(10) NOT NULL,
    seat_count  INT         NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_coaches_train_no UNIQUE (train_id, coach_no),
    CONSTRAINT fk_coaches_train FOREIGN KEY (train_id) REFERENCES trains (id),
    CONSTRAINT chk_coaches_count CHECK (seat_count > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE seats (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    coach_id    BIGINT      NOT NULL,
    seat_no     INT         NOT NULL,
    berth_type  VARCHAR(20) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_seats_coach_no UNIQUE (coach_id, seat_no),
    CONSTRAINT fk_seats_coach FOREIGN KEY (coach_id) REFERENCES coaches (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;