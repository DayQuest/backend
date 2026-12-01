package com.dayquest.contentservice.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(LegalController.class)
@AutoConfigureMockMvc(addFilters = false)
@DisplayName("LegalController Tests")
class LegalControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private StringRedisTemplate stringRedisTemplate;

    @Test
    @DisplayName("Should serve German AGB by default and for lang=de or unsupported lang")
    void shouldServeGermanAgb() throws Exception {
        mockMvc.perform(get("/legals/agb"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/markdown;charset=UTF-8"))
                .andExpect(content().string(containsString("Allgemeine Geschäftsbedingungen")));

        mockMvc.perform(get("/legals/agb").param("lang", "fr"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Allgemeine Geschäftsbedingungen")));
    }

    @Test
    @DisplayName("Should serve English AGB for lang=en and en-US")
    void shouldServeEnglishAgb() throws Exception {
        mockMvc.perform(get("/legals/agb").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/markdown;charset=UTF-8"))
                .andExpect(content().string(containsString("General Terms and Conditions")));

        mockMvc.perform(get("/legals/agb").param("lang", "en-US"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("General Terms and Conditions")));
    }

    @Test
    @DisplayName("Should serve German and English Datenschutz")
    void shouldServeDatenschutzInBothLanguages() throws Exception {
        mockMvc.perform(get("/legals/datenschutz").param("lang", "de"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/markdown;charset=UTF-8"))
                .andExpect(content().string(containsString("Datenschutzerklärung")));

        mockMvc.perform(get("/legals/datenschutz").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/markdown;charset=UTF-8"))
                .andExpect(content().string(containsString("Privacy Policy")));
    }

    @Test
    @DisplayName("Should serve German and English Imprint via /imprint and /impressum")
    void shouldServeImprintInBothLanguages() throws Exception {
        mockMvc.perform(get("/legals/imprint").param("lang", "de"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/markdown;charset=UTF-8"))
                .andExpect(content().string(containsString("Impressum")));

        mockMvc.perform(get("/legals/impressum").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/markdown;charset=UTF-8"))
                .andExpect(content().string(containsString("Imprint")));
    }

    @Test
    @DisplayName("Should return legal document metadata on /legals/info")
    void shouldReturnLegalInfo() throws Exception {
        mockMvc.perform(get("/legals/info"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.documents[2]").value("imprint"))
                .andExpect(jsonPath("$.termsVersion").value("2026-11-30"));
    }
}
