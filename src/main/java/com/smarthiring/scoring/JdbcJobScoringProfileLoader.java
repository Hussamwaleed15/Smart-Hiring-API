package com.smarthiring.scoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.applications.EducationLevel;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class JdbcJobScoringProfileLoader implements JobScoringProfileLoader {
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public JdbcJobScoringProfileLoader(JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, new ObjectMapper());
    }

    public JdbcJobScoringProfileLoader(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Override
    public Optional<JobScoringProfile> load(long jobId) {
        if (jobId <= 0) {
            return Optional.empty();
        }
        List<JobScoringProfile> rows = jdbcTemplate.query(
                "SELECT job_id, version, description, requirements::text AS requirements_json, weights::text AS weights_json FROM jobs WHERE job_id = ?",
                (rs, rowNum) -> {
                    int version = Math.max(1, rs.getInt("version"));
                    String description = rs.getString("description");
                    String reqJson = rs.getString("requirements_json");
                    String weightsJson = rs.getString("weights_json");
                    return parseProfile(jobId, version, description, reqJson, weightsJson);
                },
                jobId
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    JobScoringProfile parseProfile(long jobId, int version, String description, String reqJson, String weightsJson) {
        try {
            JsonNode reqNode = objectMapper.readTree(reqJson);
            JsonNode weightsNode = objectMapper.readTree(weightsJson);

            List<RequiredSkill> requiredSkills = new ArrayList<>();
            JsonNode reqArray = reqNode.path("required_skills");
            if (reqArray.isArray()) {
                for (JsonNode item : reqArray) {
                    String name = item.path("name").asText("");
                    int weight = item.path("weight").asInt(1);
                    boolean mustHave = item.path("must_have").asBoolean(false);
                    if (!name.isBlank()) {
                        requiredSkills.add(new RequiredSkill(name, Math.max(1, Math.min(5, weight)), mustHave));
                    }
                }
            }

            List<String> niceToHave = new ArrayList<>();
            JsonNode niceArray = reqNode.path("nice_to_have_skills");
            if (niceArray.isArray()) {
                for (JsonNode item : niceArray) {
                    String val = item.asText("");
                    if (!val.isBlank()) {
                        niceToHave.add(val);
                    }
                }
            }

            double minYears = reqNode.path("min_years_experience").asDouble(0.0);
            EducationLevel minEducation = EducationLevel.parse(reqNode.path("min_education").asText("NONE"))
                    .orElse(EducationLevel.NONE);

            ScoringWeights weights = new ScoringWeights(
                    weightsNode.path("skills").asDouble(ScoringWeights.DEFAULT.skills()),
                    weightsNode.path("experience").asDouble(ScoringWeights.DEFAULT.experience()),
                    weightsNode.path("education").asDouble(ScoringWeights.DEFAULT.education()),
                    weightsNode.path("text_similarity").asDouble(ScoringWeights.DEFAULT.textSimilarity())
            );

            return new JobScoringProfile(
                    jobId,
                    version,
                    description,
                    requiredSkills,
                    niceToHave,
                    minYears,
                    minEducation,
                    weights
            );
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to decode job scoring profile for job " + jobId, exception);
        }
    }
}
