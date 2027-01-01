package cn.rally.vo;

import cn.rally.enums.ReservationStatus;
import com.fasterxml.jackson.annotation.JsonProperty;

public record ReservationView(long id, @JsonProperty("lesson_id") long lessonId,
        ReservationStatus state, Long deadline, @JsonProperty("position_no") long position) {}
