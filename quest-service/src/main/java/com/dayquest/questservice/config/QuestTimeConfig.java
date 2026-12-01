package com.dayquest.questservice.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * The daily quest flips at midnight in this zone, not at UTC midnight
 * (which is 01:00/02:00 in Germany). Override with DAYQUEST_TIMEZONE.
 */
@Configuration
public class QuestTimeConfig {

    @Bean
    public Clock questClock(@Value("${dayquest.timezone:Europe/Berlin}") String zone) {
        return Clock.system(ZoneId.of(zone));
    }
}
