package cn.rally.vo;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record VenueView(long id, String name, String district, String address, double lng,
                        double lat, int photo, Double km) {
    public VenueView withDistance(Double distance) {
        return new VenueView(id, name, district, address, lng, lat, photo, distance);
    }
}
