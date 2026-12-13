package com.smarthiring.jobs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

record CreateJobRequest(long jobId, String title, String description, String location,
                        boolean remote, Requirements requirements, Weights weights,
                        int topN, boolean blindReview, OffsetDateTime closesAt) {
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    record Skill(String name, int weight, boolean mustHave) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    record Requirements(List<Skill> requiredSkills, List<String> niceToHaveSkills,
                        BigDecimal minYearsExperience, String minEducation) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    record Weights(BigDecimal skills, BigDecimal experience, BigDecimal education, BigDecimal textSimilarity) {
        private static final Weights DEFAULT = new Weights(new BigDecimal("0.50"), new BigDecimal("0.20"),
                new BigDecimal("0.10"), new BigDecimal("0.20"));

        static Weights read(JsonNode node) {
            if (node.isMissingNode()) return DEFAULT;
            if (!node.isObject()) throw JobRequestException.invalidWeights();
            var values = new ArrayList<BigDecimal>();
            for (String field : List.of("skills", "experience", "education", "text_similarity")) {
                JsonNode value = node.path(field);
                if (!value.isNumber()) throw JobRequestException.invalidWeights();
                BigDecimal weight = value.decimalValue();
                if (weight.compareTo(BigDecimal.ZERO) < 0 || weight.compareTo(BigDecimal.ONE) > 0) {
                    throw JobRequestException.invalidWeights();
                }
                values.add(weight);
            }
            BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            if (sum.subtract(BigDecimal.ONE).abs().compareTo(new BigDecimal("0.001")) > 0) {
                throw JobRequestException.invalidWeights();
            }
            return new Weights(values.get(0), values.get(1), values.get(2), values.get(3));
        }
    }

    static CreateJobRequest read(JsonNode body) {
        JsonNode id = required(body, "job_id");
        if (!id.isIntegralNumber() || !id.canConvertToLong()) throw JobRequestException.validation("job_id");
        String title = string(required(body, "title"), "title");
        String description = string(required(body, "description"), "description");
        if (title.trim().isEmpty() || length(title) > 200 || description.trim().isEmpty()) {
            throw JobRequestException.invalidJob("invalid title or description");
        }
        String location = nullableString(body.path("location"), "location");
        if (location != null && length(location) > 120) throw JobRequestException.invalidJob("location is too long");

        JsonNode required = required(body, "required_skills");
        if (!required.isArray()) throw JobRequestException.validation("required_skills");
        if (required.isEmpty() || required.size() > 30) throw JobRequestException.invalidJob("invalid required_skills count");
        var skills = new ArrayList<Skill>();
        for (JsonNode skill : required) {
            if (!skill.isObject()) throw JobRequestException.validation("required_skills");
            String name = string(required(skill, "name"), "name");
            skills.add(new Skill(name, integer(skill.path("weight"), "weight", 1, 1, 5),
                    bool(skill.path("must_have"), "must_have")));
        }

        var nice = new ArrayList<String>();
        JsonNode optional = body.path("nice_to_have_skills");
        if (!optional.isMissingNode()) {
            if (!optional.isArray()) throw JobRequestException.validation("nice_to_have_skills");
            if (optional.size() > 30) throw JobRequestException.invalidJob("invalid nice_to_have_skills count");
            for (JsonNode skill : optional) nice.add(string(skill, "nice_to_have_skills"));
        }
        JsonNode years = body.path("min_years_experience");
        if (!years.isMissingNode() && !years.isNumber()) throw JobRequestException.validation("min_years_experience");
        BigDecimal minimum = years.isMissingNode() ? BigDecimal.ZERO : years.decimalValue();
        if (minimum.signum() < 0) throw JobRequestException.invalidJob("minimum experience cannot be negative");
        JsonNode educationNode = body.path("min_education");
        String education = educationNode.isMissingNode() ? "NONE" : string(educationNode, "min_education");
        if (!Set.of("NONE", "HIGH_SCHOOL", "BACHELOR", "MASTER", "PHD").contains(education)) {
            throw JobRequestException.invalidJob("invalid minimum education");
        }

        return new CreateJobRequest(id.longValue(), title, description, location, bool(body.path("remote"), "remote"),
                new Requirements(List.copyOf(skills), List.copyOf(nice), minimum, education),
                Weights.read(body.path("weights")), integer(body.path("top_n"), "top_n", 10, 1, 100),
                bool(body.path("blind_review"), "blind_review"), timestamp(nullableString(body.path("closes_at"), "closes_at")));
    }

    private static int length(String value) {
        return value.codePointCount(0, value.length());
    }

    private static JsonNode required(JsonNode object, String field) {
        JsonNode value = object.path(field);
        if (value.isMissingNode()) throw JobRequestException.validation(field);
        return value;
    }

    private static String string(JsonNode node, String field) {
        if (!node.isTextual() || node.textValue().indexOf(0) >= 0) throw JobRequestException.validation(field);
        return node.textValue();
    }

    private static String nullableString(JsonNode node, String field) {
        return node.isMissingNode() || node.isNull() ? null : string(node, field);
    }

    private static int integer(JsonNode node, String field, int defaultValue, int min, int max) {
        if (node.isMissingNode()) return defaultValue;
        if (!node.isIntegralNumber()) throw JobRequestException.validation(field);
        if (!node.canConvertToInt() || node.intValue() < min || node.intValue() > max) {
            throw JobRequestException.invalidJob(field + " is outside its allowed range");
        }
        return node.intValue();
    }

    private static boolean bool(JsonNode node, String field) {
        if (node.isMissingNode()) return false;
        if (!node.isBoolean()) throw JobRequestException.validation(field);
        return node.booleanValue();
    }

    private static OffsetDateTime timestamp(String value) {
        if (value == null) return null;
        try {
            return OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException noOffset) {
            try {
                return LocalDateTime.parse(value).atOffset(ZoneOffset.UTC);
            } catch (DateTimeParseException invalid) {
                throw JobRequestException.invalidJob("invalid closes_at timestamp");
            }
        }
    }
}
