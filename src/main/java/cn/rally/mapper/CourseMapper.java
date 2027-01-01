package cn.rally.mapper;

import cn.rally.entity.Course;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CourseMapper {
    @Select("SELECT id,venue_id,title,sport,coach,minutes,photo,starts,capacity,remaining FROM lesson ORDER BY starts,id")
    List<Course> list();

    record Slot(long starts,int remaining,int minutes) {}

    @Select("SELECT starts,remaining,minutes FROM lesson WHERE id=#{id} FOR UPDATE")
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
