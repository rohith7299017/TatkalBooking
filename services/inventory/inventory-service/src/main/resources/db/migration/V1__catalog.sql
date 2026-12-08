-- Catalogue data: stations, trains, routes, daily runs, Tatkal windows, fares.
-- All timestamps are UTC.

CREATE TABLE stations (
    id    BIGINT       NOT NULL AUTO_INCREMENT,
    code  VARCHAR(10)  NOT NULL,
    name  VARCHAR(100) NOT NULL,
    city  VARCHAR(100) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_stations_code UNIQUE (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE trains (
    id      BIGINT       NOT NULL AUTO_INCREMENT,
    number  VARCHAR(10)  NOT NULL,
    name    VARCHAR(100) NOT NULL,
    active  BOOLEAN      NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    CONSTRAINT uq_trains_number UNIQUE (number)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- The route of a train as an ordered list of stops (stop_seq starts at 1).
-- arrival_min / departure_min are minutes after the ORIGIN departure, so one
-- route definition works for every date. The origin has no arrival and the
-- last stop has no departure, hence NULLable.
CREATE TABLE train_stops (
    id            BIGINT NOT NULL AUTO_INCREMENT,
    train_id      BIGINT NOT NULL,
    station_id    BIGINT NOT NULL,
    stop_seq      INT    NOT NULL,
    arrival_min   INT    NULL,
    departure_min INT    NULL,
    distance_km   INT    NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_stops_train_seq     UNIQUE (train_id, stop_seq),
    CONSTRAINT uq_stops_train_station UNIQUE (train_id, station_id),
    CONSTRAINT fk_stops_train   FOREIGN KEY (train_id)   REFERENCES trains (id),
    CONSTRAINT fk_stops_station FOREIGN KEY (station_id) REFERENCES stations (id),
    CONSTRAINT chk_stops_seq      CHECK (stop_seq >= 1),
    CONSTRAINT chk_stops_distance CHECK (distance_km >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- One train on one date. Seats are sold per RUN, not per train.
CREATE TABLE train_runs (
    id             BIGINT NOT NULL AUTO_INCREMENT,
    train_id       BIGINT NOT NULL,
    run_date       DATE   NOT NULL,
    departure_time TIME   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_runs_train_date UNIQUE (train_id, run_date),
    CONSTRAINT fk_runs_train FOREIGN KEY (train_id) REFERENCES trains (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- When Tatkal booking is open for a run and class.
CREATE TABLE tatkal_windows (
    id                 BIGINT      NOT NULL AUTO_INCREMENT,
    train_run_id       BIGINT      NOT NULL,
    class_code         VARCHAR(10) NOT NULL,
    opens_at           DATETIME    NOT NULL,
    closes_at          DATETIME    NOT NULL,
    admit_rate_per_sec INT         NOT NULL,
    status             VARCHAR(20) NOT NULL DEFAULT 'SCHEDULED',
    PRIMARY KEY (id),
    CONSTRAINT uq_windows_run_class UNIQUE (train_run_id, class_code),
    CONSTRAINT fk_windows_run FOREIGN KEY (train_run_id) REFERENCES train_runs (id),
    CONSTRAINT chk_windows_status CHECK (status IN ('SCHEDULED', 'OPEN', 'CLOSED')),
    CONSTRAINT chk_windows_times  CHECK (opens_at < closes_at),
    CONSTRAINT chk_windows_rate   CHECK (admit_rate_per_sec > 0),
    -- The window status job runs every second and looks up by status and time.
    INDEX idx_windows_status_opens  (status, opens_at),
    INDEX idx_windows_status_closes (status, closes_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Pricing per class. Fare = base_fare + per_km * distance, plus the Tatkal
-- charge = that base * tatkal_pct / 100.
CREATE TABLE class_fares (
    class_code  VARCHAR(10)   NOT NULL,
    base_fare   DECIMAL(10,2) NOT NULL,
    per_km      DECIMAL(10,2) NOT NULL,
    tatkal_pct  DECIMAL(5,2)  NOT NULL,
    PRIMARY KEY (class_code),
    CONSTRAINT chk_fares_nonneg CHECK (base_fare >= 0 AND per_km >= 0 AND tatkal_pct >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;