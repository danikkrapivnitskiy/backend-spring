package com.example.tasks.config;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * Strict JSON input: no silent reshaping (the float-to-int rule lives in {@code application.yml}).
 */
@Configuration(proxyBeanMethods = false)
public class JacksonConfig {

    @Bean
    JacksonModule strictInstantModule() {
        return new SimpleModule("strict-instant")
                .addDeserializer(Instant.class, new StrictInstantDeserializer());
    }

    // Jackson's built-in Instant reader also takes bare numbers (epoch seconds); a number is not an
    // ISO-8601
    // instant, and accepting one would hide client bugs, so only strings are allowed.
    static final class StrictInstantDeserializer extends ValueDeserializer<Instant> {

        @Override
        public Instant deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.hasToken(JsonToken.VALUE_STRING)) {
                return (Instant) context.handleUnexpectedToken(Instant.class, parser);
            }
            String text = parser.getString().strip();
            try {
                return Instant.parse(text);
            } catch (DateTimeParseException ex) {
                throw context.weirdStringException(text, Instant.class, "not an ISO-8601 instant");
            }
        }
    }
}
