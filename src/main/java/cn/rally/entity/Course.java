package cn.rally.entity;

public record Course(long id, long venueId, String title, String sport, String coach,
                     int minutes, int photo, long starts, int capacity, int remaining) {}
