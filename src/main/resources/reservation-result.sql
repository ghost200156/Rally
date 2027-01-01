CREATE TABLE IF NOT EXISTS reservation_result (
 request_id CHAR(36) PRIMARY KEY, athlete_id BIGINT NOT NULL,
 lesson_id BIGINT NOT NULL, outcome VARCHAR(12) NOT NULL
);
