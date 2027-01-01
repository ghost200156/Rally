package cn.rally;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
interface LessonMapper {
    record Lesson(long id,long venueId,String title,String sport,String coach,int minutes,
                  int photo,long starts,int capacity,int remaining) {}

    @Select("SELECT * FROM lesson ORDER BY starts,id")
    List<Lesson> list();

    record Slot(long starts,int remaining) {}

    @Select("SELECT starts,remaining FROM lesson WHERE id=#{id} FOR UPDATE")
    Slot lockForReservation(long id);

    @Select("SELECT starts FROM lesson WHERE id=#{id} FOR UPDATE")
    Long lock(long id);

    @Update("""
        UPDATE lesson SET remaining=remaining-1 WHERE id=#{id} AND remaining>0
        AND capacity>(SELECT count(*) FROM booking WHERE lesson_id=#{id}
            AND active=1 AND state IN ('HELD','CONFIRMED'))
        """)
    int take(long id);

    @Update("UPDATE lesson SET remaining=remaining+1 WHERE id=#{id} AND remaining<capacity")
    int release(long id);
}
