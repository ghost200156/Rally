package cn.rally.controller;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:contract;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc
@Transactional
class ApiContractTest {
    @Autowired MockMvc mvc;

    @Test void communityUsesTheSameGuestAndJsonFields() throws Exception {
        Cookie guest=mvc.perform(get("/api/home")).andExpect(jsonPath("$.venues[0].lng").isNumber())
                .andReturn().getResponse().getCookie("rally");
        mvc.perform(post("/api/notes").cookie(guest).header("X-Rally","1")
                .contentType("application/json").content("""
                {"body":"morning run","photo":2}
                """)).andExpect(status().isOk());
        mvc.perform(get("/api/notes").cookie(guest)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].body").value("morning run"))
                .andExpect(jsonPath("$[0].athlete_id").isNumber())
                .andExpect(jsonPath("$[0].liked").value(0));
    }

    @Test void guestCanReserveAndKeepBookingAfterRegistration() throws Exception {
        Cookie guest=mvc.perform(get("/api/home")).andExpect(status().isOk())
                .andExpect(jsonPath("$.registered").value(false))
                .andExpect(jsonPath("$.lessons[0].venueId").isNumber())
                .andReturn().getResponse().getCookie("rally");
        mvc.perform(post("/api/reserve/3").cookie(guest)).andExpect(status().isForbidden());
        mvc.perform(post("/api/reserve/3").cookie(guest).header("X-Rally","1")).andExpect(status().isOk());
        Cookie member=mvc.perform(post("/api/auth/register").cookie(guest).header("X-Rally","1")
                .contentType("application/json").content("""
                {"phone":"13900000001","password":"test-only-123","name":"runner"}
                """)).andExpect(status().isOk()).andReturn().getResponse().getCookie("rally");
        mvc.perform(get("/api/bookings").cookie(member)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].lesson_id").value(3))
                .andExpect(jsonPath("$[0].priceFen").value(3900))
                .andExpect(jsonPath("$[0].state").value("UNPAID"));
        mvc.perform(post("/api/reserve/6").cookie(member).header("X-Rally","1"))
                .andExpect(status().isConflict());
    }
}