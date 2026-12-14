package com.smarthiring.messaging;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * Converts messages to and from the JSON of the Kafka contract. Field names are written explicitly with
 * {@code @JsonProperty} on the records, timestamps are ISO 8601 in UTC.
 *
 * <p>Reading is tolerant: unknown fields are ignored, so a newer producer can add fields without breaking
 * older consumers. Missing required fields and malformed JSON raise {@link MessageFormatException}.
 */
public final class MessageCodec {
    /** The only schema version that exists today. Increase it when a change is not backward compatible. */
    public static final int SCHEMA_VERSION = 1;

    private static final ObjectMapper MAPPER = createMapper();

    private MessageCodec() {
    }

    public static byte[] encode(ApplicationMessage message) {
        return write(message);
    }

    public static byte[] encode(RescoreMessage message) {
        return write(message);
    }

    public static ApplicationMessage decodeApplication(byte[] payload) {
        return read(payload, ApplicationMessage.class);
    }

    public static RescoreMessage decodeRescore(byte[] payload) {
        return read(payload, RescoreMessage.class);
    }

    /**
     * Accepts a missing header (producers that follow only the public contract do not send it) and version 1.
     * Anything else is a message from a newer producer that this consumer cannot interpret.
     */
    public static void requireSupportedVersion(String headerValue) {
        if (headerValue == null) {
            return;
        }
        if (!headerValue.equals(Integer.toString(SCHEMA_VERSION))) {
            throw new MessageFormatException("Unsupported schema version: " + headerValue);
        }
    }

    private static byte[] write(Object message) {
        try {
            return MAPPER.writeValueAsBytes(message);
        } catch (IOException exception) {
            throw new MessageFormatException("Cannot serialize " + message.getClass().getSimpleName(), exception);
        }
    }

    private static <T> T read(byte[] payload, Class<T> type) {
        if (payload == null || payload.length == 0) {
            throw new MessageFormatException("Empty " + type.getSimpleName() + " payload");
        }
        try {
            return MAPPER.readValue(payload, type);
        } catch (IOException | RuntimeException exception) {
            throw new MessageFormatException("Invalid " + type.getSimpleName() + ": " + exception.getMessage(), exception);
        }
    }

    private static ObjectMapper createMapper() {
        SimpleModule instants = new SimpleModule();
        instants.addSerializer(Instant.class, new JsonSerializer<>() {
            @Override
            public void serialize(Instant value, JsonGenerator generator, SerializerProvider provider) throws IOException {
                generator.writeString(value.toString());
            }
        });
        instants.addDeserializer(Instant.class, new JsonDeserializer<>() {
            @Override
            public Instant deserialize(JsonParser parser, DeserializationContext context) throws IOException {
                String text = parser.getValueAsString();
                if (text == null) {
                    throw context.weirdStringException(null, Instant.class, "timestamp must be an ISO 8601 string");
                }
                return parseInstant(text);
            }
        });
        return new ObjectMapper()
                .registerModule(instants)
                .setSerializationInclusion(JsonInclude.Include.NON_NULL)
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    /** ISO 8601. A value without a timezone suffix is UTC, as the API contract says. */
    static Instant parseInstant(String text) {
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException withOffsetFailed) {
            try {
                return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException withoutOffsetFailed) {
                throw new IllegalArgumentException("Not an ISO 8601 timestamp: " + text, withoutOffsetFailed);
            }
        }
    }
}
