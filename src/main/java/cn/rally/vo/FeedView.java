package cn.rally.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

public record FeedView(long id, String body, int photo, long created,
                       @JsonProperty("athlete_id") long athleteId, String nickname,
                       long cheers, int liked, int followed) {}
