package cn.rally.mapper;

import cn.rally.entity.Course;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CourseMapper {
    @Select("SELECT id,venue_id,title,sport,coach,minutes,photo,starts,capacity,remaining FROM lesson ORDER BY starts,id")
    List<Course> list();

}
