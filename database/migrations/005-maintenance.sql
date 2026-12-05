-- Maintenance reminders: per-vehicle service tasks due by distance and/or time,
-- with a history of when each was done. The newest history entry is the
-- "last done" baseline; a task always keeps at least one entry.
CREATE TABLE IF NOT EXISTS maintenance_tasks (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    car_id BIGINT UNSIGNED NOT NULL,
    name VARCHAR(100) NOT NULL,
    interval_km DECIMAL(12,3) NULL,
    interval_months SMALLINT UNSIGNED NULL,
    notes VARCHAR(500) NOT NULL DEFAULT '',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY maintenance_tasks_owner_id (user_id, id),
    KEY maintenance_tasks_owner_car (user_id, car_id),
    CONSTRAINT maintenance_tasks_car_fk FOREIGN KEY (user_id, car_id) REFERENCES cars(user_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS maintenance_log (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    task_id BIGINT UNSIGNED NOT NULL,
    done_at DATE NOT NULL,
    odometer_km DECIMAL(14,5) NULL,
    cost DECIMAL(15,2) NULL,
    notes VARCHAR(500) NOT NULL DEFAULT '',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY maintenance_log_task_date (user_id, task_id, done_at),
    CONSTRAINT maintenance_log_task_fk FOREIGN KEY (user_id, task_id) REFERENCES maintenance_tasks(user_id, id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
