package net.stoerr.minichatgpt.mapper;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;

/**
 * Formats timestamps for API responses.
 */
@Component
public class ApiTimeMapper {

    public String format(Instant instant) {
        return instant == null ? null : DateTimeFormatter.ISO_INSTANT.format(instant);
    }
}
