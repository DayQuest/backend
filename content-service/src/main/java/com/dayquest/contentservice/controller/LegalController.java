package com.dayquest.contentservice.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/legals")
@Tag(name = "Legals", description = "Bilingual DE/EN Terms of Service (AGB) and Privacy Policy (Datenschutz)")
public class LegalController {

    private static final MediaType MARKDOWN_UTF8 = MediaType.parseMediaType("text/markdown; charset=UTF-8");

    @GetMapping(value = "/agb", produces = "text/markdown; charset=UTF-8")
    @Operation(summary = "Get Terms of Service (AGB) in German or English", security = {})
    public ResponseEntity<String> getAgb(@RequestParam(value = "lang", defaultValue = "de") String lang) {
        String resource = isEnglish(lang) ? "AGBsDayQuest_en.md" : "AGBsDayQuest_de.md";
        return serveMarkdown(resource);
    }

    @GetMapping(value = "/datenschutz", produces = "text/markdown; charset=UTF-8")
    @Operation(summary = "Get Privacy Policy (Datenschutz) in German or English", security = {})
    public ResponseEntity<String> getDatenschutz(@RequestParam(value = "lang", defaultValue = "de") String lang) {
        String resource = isEnglish(lang) ? "DatenschutzDayQuest_en.md" : "DatenschutzDayQuest_de.md";
        return serveMarkdown(resource);
    }

    @GetMapping(value = {"/imprint", "/impressum"}, produces = "text/markdown; charset=UTF-8")
    @Operation(summary = "Get Imprint (Impressum) in German or English", security = {})
    public ResponseEntity<String> getImprint(@RequestParam(value = "lang", defaultValue = "de") String lang) {
        String resource = isEnglish(lang) ? "ImpressumDayQuest_en.md" : "ImpressumDayQuest_de.md";
        return serveMarkdown(resource);
    }

    @GetMapping(value = "/info", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Get legal document metadata and supported languages", security = {})
    public ResponseEntity<Map<String, Object>> getLegalInfo() {
        return ResponseEntity.ok(Map.of(
                "documents", List.of("agb", "datenschutz", "imprint"),
                "languages", List.of("de", "en"),
                "termsVersion", "2026-11-30",
                "lastUpdated", "2026-12-01"
        ));
    }

    private boolean isEnglish(String lang) {
        if (lang == null || lang.isBlank()) {
            return false;
        }
        String normalized = lang.trim().toLowerCase(Locale.ROOT);
        return normalized.equals("en") || normalized.startsWith("en-") || normalized.startsWith("en_");
    }

    private ResponseEntity<String> serveMarkdown(String resourceName) {
        ClassPathResource resource = new ClassPathResource(resourceName);
        if (!resource.exists()) {
            return ResponseEntity.notFound().build();
        }
        try (InputStream inputStream = resource.getInputStream()) {
            String content = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
            return ResponseEntity.ok()
                    .contentType(MARKDOWN_UTF8)
                    .body(content);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }
}
