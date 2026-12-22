package com.matmuh.matmuhsite.webAPI.controllers;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Anonime açık iki uç tek istekle sınırsız iş yaptırabiliyordu: slug başına sorgu, gün başına kayıt.
@SpringBootTest
class PublicQueryLimitsTest {

    @Autowired
    WebApplicationContext context;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    Filter securityFilterChain;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
    }

    private ResultActions lookup(int distinctSlugs, String... extra) throws Exception {
        var slugs = IntStream.range(0, distinctSlugs).mapToObj(i -> "limit-" + i).collect(Collectors.joining(","));
        return mvc.perform(get("/api/cms/collections/news/lookup")
                .param("slugs", extra.length == 0 ? slugs : slugs + "," + String.join(",", extra)));
    }

    private ResultActions calendar(String from, String to) throws Exception {
        return mvc.perform(get("/api/calendar").param("from", from).param("to", to).header("Accept-Language", "tr"));
    }

    @Test
    void lookupResolvesAtMostAHundredDistinctSlugs() throws Exception {
        lookup(100, "limit-0", "limit-1").andExpect(status().isOk());

        lookup(101).andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail", containsString("100")));
    }

    @Test
    void calendarCoversAtMostAYear() throws Exception {
        calendar("2026-09-01", "2027-09-02").andExpect(status().isOk());

        calendar("2026-09-01", "2027-09-03").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("366")));
        calendar("0001-01-01", "9999-12-31").andExpect(status().isBadRequest());
    }
}
