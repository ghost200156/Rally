CREATE TABLE athlete (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, nickname VARCHAR(36) NOT NULL, phone VARCHAR(11) UNIQUE, password_hash VARCHAR(60), token VARCHAR(36) UNIQUE, expires BIGINT
);
CREATE TABLE venue (
 id BIGINT PRIMARY KEY, name VARCHAR(64), district VARCHAR(30), address VARCHAR(100),
 lng DOUBLE, lat DOUBLE, photo INT
);
CREATE TABLE lesson (
 id BIGINT PRIMARY KEY, venue_id BIGINT NOT NULL REFERENCES venue(id),
 title VARCHAR(64), sport VARCHAR(16), coach VARCHAR(32), minutes INT, photo INT,
 starts BIGINT NOT NULL, capacity INT NOT NULL, remaining INT NOT NULL,
 CHECK (remaining BETWEEN 0 AND capacity)
);
CREATE TABLE booking (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, athlete_id BIGINT NOT NULL REFERENCES athlete(id),
 lesson_id BIGINT NOT NULL REFERENCES lesson(id), state VARCHAR(12) NOT NULL,
 deadline BIGINT, active INT, UNIQUE(lesson_id,athlete_id,active)
);
CREATE INDEX mine ON booking(athlete_id,active,id);
CREATE INDEX expired ON booking(state,deadline);
CREATE INDEX queue_order ON booking(lesson_id,state,id);
CREATE TABLE punch (
 athlete_id BIGINT, day_key DATE, PRIMARY KEY(athlete_id,day_key)
);
CREATE TABLE note (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, athlete_id BIGINT NOT NULL REFERENCES athlete(id),
 body VARCHAR(360), photo INT, created BIGINT
);
CREATE TABLE following (
 athlete_id BIGINT, author BIGINT, PRIMARY KEY(athlete_id,author)
);
CREATE INDEX fans ON following(author,athlete_id);
CREATE TABLE applause (
 athlete_id BIGINT, note_id BIGINT, PRIMARY KEY(athlete_id,note_id)
);
CREATE INDEX cheers ON applause(note_id);
CREATE TABLE dispatch (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, kind VARCHAR(12), ref_id BIGINT, due BIGINT
);

CREATE INDEX dispatch_due ON dispatch(due,id);
