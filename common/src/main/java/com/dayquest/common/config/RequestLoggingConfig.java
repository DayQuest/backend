package com.dayquest.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.CommonsRequestLoggingFilter;

/**
 * Configuration for logging HTTP requests.
 *
 * <p>Only the method, URI and client info are logged. Payloads, headers and query
 * strings are deliberately excluded: they carry passwords (login/register/reset),
 * bearer tokens ({@code Authorization}) and one-time tokens in verify/reset links.
 */
@Configuration
public class RequestLoggingConfig {

    @Bean
    public CommonsRequestLoggingFilter requestLoggingFilter() {
        CommonsRequestLoggingFilter filter = new CommonsRequestLoggingFilter();

        filter.setIncludeQueryString(false);
        filter.setIncludePayload(false);
        filter.setIncludeHeaders(false);
        filter.setIncludeClientInfo(true);
        filter.setBeforeMessagePrefix("==> REQUEST: ");
        filter.setAfterMessagePrefix("==> REQUEST COMPLETE: ");

        return filter;
    }
}
