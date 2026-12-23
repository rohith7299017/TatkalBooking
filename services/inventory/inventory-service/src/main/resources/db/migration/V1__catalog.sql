CREATE TABLE stations (
    id      BIGINT       NOT NULL AUTO_INCREMENT,
    code    VARCHAR(16)  NOT NULL,
    name    VARCHAR(120) NOT NULL,
    city    VARCHAR(100) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_stations_code UNIQUE (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE trains (
    id      BIGINT       NOT NULL AUTO_INCREMENT,
    number  VARCHAR(16)  NOT NULL,
    name    VARCHAR(150) NOT NULL,
    active  BOOLEAN      NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    CONSTRAINT uk_trains_number UNIQUE (number)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE train_stops (
    id             BIGINT NOT NULL AUTO_INCREMENT,
    train_id       BIGINT NOT NULL,
    station_id     BIGINT NOT NULL,
    stop_seq       INT    NOT NULL,
    arrival_min    INT    NOT NULL,
    departure_min  INT    NOT NULL,
    distance_km    INT    NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_train_stops_seq UNIQUE (train_id, stop_seq),
    CONSTRAINT uk_train_stops_station UNIQUE (train_id, station_id),
    CONSTRAINT fk_train_stops_train FOREIGN KEY (train_id) REFERENCES trains (id) ON DELETE CASCADE,
    CONSTRAINT fk_train_stops_station FOREIGN KEY (station_id) REFERENCES stations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE train_runs (
    id              BIGINT NOT NULL AUTO_INCREMENT,
    train_id        BIGINT NOT NULL,
    run_date        DATE   NOT NULL,
    departure_time  TIME   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_train_runs_train_date UNIQUE (train_id, run_date),
    CONSTRAINT fk_train_runs_train FOREIGN KEY (train_id) REFERENCES trains (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE tatkal_windows (
    id                 BIGINT      NOT NULL AUTO_INCREMENT,
    train_run_id       BIGINT      NOT NULL,
    class_code         VARCHAR(8)  NOT NULL,
    opens_at           DATETIME    NOT NULL,
    closes_at          DATETIME    NOT NULL,
    admit_rate_per_sec INT         NOT NULL,
    status             VARCHAR(16) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_tatkal_windows_run_class UNIQUE (train_run_id, class_code),
    CONSTRAINT fk_tatkal_windows_run FOREIGN KEY (train_run_id) REFERENCES train_runs (id) ON DELETE CASCADE,
    CONSTRAINT chk_tatkal_window_status CHECK (status IN ('SCHEDULED', 'OPEN', 'CLOSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE class_fares (
    class_code  VARCHAR(8)    NOT NULL,
    base_fare   DECIMAL(10,2) NOT NULL,
    per_km      DECIMAL(10,2) NOT NULL,
    tatkal_pct  DECIMAL(5,2)  NOT NULL,
    PRIMARY KEY (class_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
