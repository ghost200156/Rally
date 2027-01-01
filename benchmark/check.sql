SELECT state,COUNT(*) AS total,COUNT(DISTINCT athlete_id) AS users_count
FROM booking WHERE lesson_id=9001 GROUP BY state;
SELECT l.capacity,l.remaining,SUM(b.state IN ('HELD','CONFIRMED')) occupied,
       l.capacity-l.remaining-SUM(b.state IN ('HELD','CONFIRMED')) AS discrepancy,
       COUNT(b.id)-COUNT(DISTINCT b.athlete_id) AS duplicates
FROM lesson l JOIN booking b ON l.id=b.lesson_id AND b.active=1
WHERE l.id=9001 GROUP BY l.id;
SELECT kind,count(*) pending FROM dispatch GROUP BY kind;
