package cn.rally.mapper;

import cn.rally.vo.VenueView;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface HomeMapper {
    @Select("SELECT id,name,district,address,lng,lat,photo,NULL AS km FROM venue")
    List<VenueView> venues();

    @Select("SELECT id,name,district,address,lng,lat,photo,NULL AS km FROM venue WHERE id=#{id}")
    VenueView venue(long id);

    @Select("SELECT day_key FROM punch WHERE athlete_id=#{user} AND day_key>=#{since}")
    List<LocalDate> dates(long user,LocalDate since);

    record Profile(String nickname,boolean registered) {}

    @Select("SELECT nickname,phone IS NOT NULL AS registered FROM athlete WHERE id=#{user}")
    Profile profile(long user);
}
