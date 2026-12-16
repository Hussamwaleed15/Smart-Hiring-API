package com.smarthiring.jobs;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

record UpdateJobRequest(
        boolean hasTitle, String title,
        boolean hasDescription, String description,
        boolean hasLocation, String location,
        boolean hasRemote, boolean remote,
        boolean hasRequiredSkills, List<CreateJobRequest.Skill> requiredSkills,
        boolean hasNiceToHaveSkills, List<String> niceToHaveSkills,
        boolean hasMinYearsExperience, BigDecimal minYearsExperience,
        boolean hasMinEducation, String minEducation,
        boolean hasWeights, CreateJobRequest.Weights weights,
        boolean hasTopN, int topN,
        boolean hasBlindReview, boolean blindReview,
        boolean hasClosesAt, OffsetDateTime closesAt
) {
    static UpdateJobRequest read(JsonNode body) {
        if (!body.isObject()) {
            throw new JobRequestException(org.springframework.http.HttpStatus.BAD_REQUEST, "INVALID_BODY", "expected a JSON object");
        }
        if (body.has("job_id")) {
            throw JobRequestException.validation("job_id");
        }

        boolean hasTitle = body.has("title");
        String title = null;
        if (hasTitle) {
            title = requireText(body.get("title"), "title");
            if (title.trim().isEmpty() || codePoints(title) > 200) {
                throw JobRequestException.invalidJob("invalid title");
            }
        }

        boolean hasDescription = body.has("description");
        String description = null;
        if (hasDescription) {
            description = requireText(body.get("description"), "description");
            if (description.trim().isEmpty()) {
                throw JobRequestException.invalidJob("invalid description");
            }
        }

        boolean hasLocation = body.has("location");
        String location = null;
        if (hasLocation) {
            JsonNode locNode = body.get("location");
            if (!locNode.isNull()) {
                location = requireText(locNode, "location");
                if (codePoints(location) > 120) {
                    throw JobRequestException.invalidJob("location is too long");
                }
            }
        }

        boolean hasRemote = body.has("remote");
        boolean remote = false;
        if (hasRemote) {
            remote = requireBoolean(body.get("remote"), "remote");
        }

        boolean hasRequiredSkills = body.has("required_skills");
        List<CreateJobRequest.Skill> requiredSkills = null;
        if (hasRequiredSkills) {
            JsonNode skillsNode = body.get("required_skills");
            if (!skillsNode.isArray()) {
                throw JobRequestException.validation("required_skills");
            }
            if (skillsNode.isEmpty() || skillsNode.size() > 30) {
                throw JobRequestException.invalidJob("invalid required_skills count");
            }
            var parsed = new ArrayList<CreateJobRequest.Skill>();
            for (JsonNode skillNode : skillsNode) {
                if (!skillNode.isObject()) {
                    throw JobRequestException.validation("required_skills");
                }
                JsonNode nameNode = skillNode.path("name");
                if (nameNode.isMissingNode()) {
                    throw JobRequestException.validation("name");
                }
                String name = requireText(nameNode, "name");
                int weight = readInt(skillNode.path("weight"), "weight", 1, 1, 5);
                boolean mustHave = skillNode.has("must_have") && requireBoolean(skillNode.get("must_have"), "must_have");
                parsed.add(new CreateJobRequest.Skill(name, weight, mustHave));
            }
            requiredSkills = List.copyOf(parsed);
        }

        boolean hasNice = body.has("nice_to_have_skills");
        List<String> niceToHave = null;
        if (hasNice) {
            JsonNode niceNode = body.get("nice_to_have_skills");
            if (!niceNode.isArray()) {
                throw JobRequestException.validation("nice_to_have_skills");
            }
            if (niceNode.size() > 30) {
                throw JobRequestException.invalidJob("invalid nice_to_have_skills count");
            }
            var parsed = new ArrayList<String>();
            for (JsonNode item : niceNode) {
                parsed.add(requireText(item, "nice_to_have_skills"));
            }
            niceToHave = List.copyOf(parsed);
        }

        boolean hasMinYears = body.has("min_years_experience");
        BigDecimal minYears = null;
        if (hasMinYears) {
            JsonNode yearsNode = body.get("min_years_experience");
            if (!yearsNode.isNumber()) {
                throw JobRequestException.validation("min_years_experience");
            }
            minYears = yearsNode.decimalValue();
            if (minYears.signum() < 0) {
                throw JobRequestException.invalidJob("minimum experience cannot be negative");
            }
        }

        boolean hasMinEducation = body.has("min_education");
        String minEducation = null;
        if (hasMinEducation) {
            minEducation = requireText(body.get("min_education"), "min_education");
            if (!Set.of("NONE", "HIGH_SCHOOL", "BACHELOR", "MASTER", "PHD").contains(minEducation)) {
                throw JobRequestException.invalidJob("invalid minimum education");
            }
        }

        boolean hasWeights = body.has("weights");
        CreateJobRequest.Weights weights = null;
        if (hasWeights) {
            weights = CreateJobRequest.Weights.read(body.get("weights"));
        }

        boolean hasTopN = body.has("top_n");
        int topN = 10;
        if (hasTopN) {
            topN = readInt(body.get("top_n"), "top_n", 10, 1, 100);
        }

        boolean hasBlindReview = body.has("blind_review");
        boolean blindReview = false;
        if (hasBlindReview) {
            blindReview = requireBoolean(body.get("blind_review"), "blind_review");
        }

        boolean hasClosesAt = body.has("closes_at");
        OffsetDateTime closesAt = null;
        if (hasClosesAt) {
            JsonNode closesNode = body.get("closes_at");
            if (!closesNode.isNull()) {
                closesAt = parseTimestamp(requireText(closesNode, "closes_at"));
            }
        }

        return new UpdateJobRequest(
                hasTitle, title,
                hasDescription, description,
                hasLocation, location,
                hasRemote, remote,
                hasRequiredSkills, requiredSkills,
                hasNice, niceToHave,
                hasMinYears, minYears,
                hasMinEducation, minEducation,
                hasWeights, weights,
                hasTopN, topN,
                hasBlindReview, blindReview,
                hasClosesAt, closesAt
        );
    }

    private static int codePoints(String value) {
        return value.codePointCount(0, value.length());
    }

    private static String requireText(JsonNode node, String field) {
        if (node == null || !node.isTextual() || node.textValue().indexOf(0) >= 0) {
            throw JobRequestException.validation(field);
        }
        return node.textValue();
    }

    private static boolean requireBoolean(JsonNode node, String field) {
        if (node == null || !node.isBoolean()) {
            throw JobRequestException.validation(field);
        }
        return node.booleanValue();
    }

    private static int readInt(JsonNode node, String field, int defaultValue, int min, int max) {
        if (node == null || node.isMissingNode()) {
            return defaultValue;
        }
        if (!node.isIntegralNumber()) {
            throw JobRequestException.validation(field);
        }
        if (!node.canConvertToInt() || node.intValue() < min || node.intValue() > max) {
            throw JobRequestException.invalidJob(field + " is outside its allowed range");
        }
        return node.intValue();
    }

    private static OffsetDateTime parseTimestamp(String value) {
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
