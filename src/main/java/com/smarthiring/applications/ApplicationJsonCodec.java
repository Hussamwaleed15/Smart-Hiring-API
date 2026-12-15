package com.smarthiring.applications;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * Contract JSON serializer/deserializer for application DTOs with exact 400 error mapping.
 */
public final class ApplicationJsonCodec {
    private final ObjectMapper objectMapper;

    public ApplicationJsonCodec() {
        this(createContractObjectMapper());
    }

    public ApplicationJsonCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public static ObjectMapper createContractObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mapper.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        mapper.enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        mapper.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        mapper.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        mapper.coercionConfigFor(LogicalType.Float)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        mapper.coercionConfigFor(LogicalType.Integer)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        mapper.coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        return mapper;
    }

    public ApplicationSubmissionRequest readSingleSubmission(String json) {
        return readValue(json, ApplicationSubmissionRequest.class);
    }

    public BatchApplicationRequest readBatchSubmission(String json) {
        return readValue(json, BatchApplicationRequest.class);
    }

    public ApplicationViewResponse readApplicationView(String json) {
        return readValue(json, ApplicationViewResponse.class);
    }

    public String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to serialize contract DTO", exception);
        }
    }

    private <T> T readValue(String json, Class<T> targetType) {
        if (json == null || json.isBlank()) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_BODY,
                    "request body must not be empty"
            );
        }
        try {
            T result = objectMapper.readValue(json, targetType);
            if (result == null) {
                throw new ApplicationContractException(
                        ApplicationErrorCode.INVALID_BODY,
                        "request body must be a JSON object"
                );
            }
            return result;
        } catch (JsonParseException exception) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_JSON,
                    "malformed JSON payload",
                    exception
            );
        } catch (MismatchedInputException exception) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_BODY,
                    "JSON body does not match expected contract schema",
                    exception
            );
        } catch (JsonProcessingException exception) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_JSON,
                    "invalid JSON payload",
                    exception
            );
        }
    }
}
