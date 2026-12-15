package com.mudson.controller;

import com.mudson.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CorsConfigTest {

    @Autowired private MockMvc mockMvc;

    @Test
    void preflightFromPortfolioIsAllowed() throws Exception {
        mockMvc.perform(options("/api/accounts/deposit")
                        .header("Origin", "https://tolu-ogunwole.dev")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://tolu-ogunwole.dev"));
    }

    @Test
    void simpleGetFromPortfolioCarriesAllowOrigin() throws Exception {
        mockMvc.perform(get("/api/health").header("Origin", "https://tolu-ogunwole.dev"))
                .andExpect(header().string("Access-Control-Allow-Origin", "https://tolu-ogunwole.dev"));
    }

    @Test
    void preflightFromOtherSiteIsRejected() throws Exception {
        mockMvc.perform(options("/api/accounts/deposit")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }
}
