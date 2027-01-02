CREATE TABLE IF NOT EXISTS reservation_result (
 request_id CHAR(36) PRIMARY KEY, athlete_id BIGINT NOT NULL,
 lesson_id BIGINT NOT NULL, outcome VARCHAR(12) NOT NULL
);

INSERT INTO dispatch(kind,ref_id,due) SELECT 'close',id,deadline FROM booking WHERE state='HELD';
DELETE FROM dispatch WHERE kind='expire';
UPDATE booking SET state='PAID' WHERE state='CONFIRMED';
UPDATE booking SET state='UNPAID' WHERE state='HELD';
UPDATE booking SET state='CLOSED',active=NULL WHERE state IN ('WAITING','CANCELLED');
