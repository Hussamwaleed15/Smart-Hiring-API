package com.smarthiring.applications;

import com.smarthiring.ranking.SkillAliasNormalizer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public record ApplicationSearchCriteria(
        long jobId,
        Optional<ApplicationDecision> decision,
        Optional<ProcessingStatus> processingStatus,
        BigDecimal minScore,
        List<String> requiredSkills,
        Optional<Boolean> knockedOut,
        Optional<String> queryText,
        ApplicationSortField sort,
        int limit,
        int offset
) {
    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 500;

    public ApplicationSearchCriteria {
        if (jobId <= 0) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.VALIDATION_ERROR,
                    "job_id must be a positive integer"
            );
        }
        decision = decision == null ? Optional.empty() : decision;
        processingStatus = processingStatus == null ? Optional.empty() : processingStatus;
        minScore = minScore == null ? BigDecimal.ZERO : minScore;
        if (minScore.compareTo(BigDecimal.ZERO) < 0 || minScore.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.VALIDATION_ERROR,
                    "min_score must be between 0 and 100"
            );
        }
        requiredSkills = requiredSkills == null ? List.of() : List.copyOf(requiredSkills);
        knockedOut = knockedOut == null ? Optional.empty() : knockedOut;
        queryText = queryText == null ? Optional.empty() : queryText.map(String::trim).filter(s -> !s.isEmpty());
        sort = sort == null ? ApplicationSortField.SCORE : sort;
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.VALIDATION_ERROR,
                    "limit must be between 1 and " + MAX_LIMIT
            );
        }
        if (offset < 0) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.VALIDATION_ERROR,
                    "offset must be >= 0"
            );
        }
    }

    public static ApplicationSearchCriteria parse(
            long jobId,
            String decisionParam,
            String processingStatusParam,
            BigDecimal minScoreParam,
            List<String> skillParams,
            String knockedOutParam,
            String qParam,
            String sortParam,
            Integer limitParam,
            Integer offsetParam
    ) {
        Optional<ApplicationDecision> parsedDecision = parseDecision(decisionParam);
        Optional<ProcessingStatus> parsedStatus = parseProcessingStatus(processingStatusParam);
        BigDecimal effectiveMinScore = minScoreParam == null ? BigDecimal.ZERO : minScoreParam;
        List<String> normalizedSkills = normalizeSkills(skillParams);
        Optional<Boolean> parsedKnockedOut = parseKnockedOut(knockedOutParam);
        Optional<String> parsedQ = qParam == null || qParam.isBlank() ? Optional.empty() : Optional.of(qParam.trim());
        ApplicationSortField parsedSort = ApplicationSortField.fromQueryParam(sortParam);
        int effectiveLimit = limitParam == null ? DEFAULT_LIMIT : limitParam;
        int effectiveOffset = offsetParam == null ? 0 : offsetParam;

        return new ApplicationSearchCriteria(
                jobId,
                parsedDecision,
                parsedStatus,
                effectiveMinScore,
                normalizedSkills,
                parsedKnockedOut,
                parsedQ,
                parsedSort,
                effectiveLimit,
                effectiveOffset
        );
    }

    private static Optional<ApplicationDecision> parseDecision(String raw) {
        if (raw == null || raw.isBlank() || "all".equalsIgnoreCase(raw.trim())) {
            return Optional.empty();
        }
        try {
            return Optional.of(ApplicationDecision.valueOf(raw.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.VALIDATION_ERROR,
                    "decision must be one of: all, new, shortlisted, rejected, hired"
            );
        }
    }

    private static Optional<ProcessingStatus> parseProcessingStatus(String raw) {
        if (raw == null || raw.isBlank() || "all".equalsIgnoreCase(raw.trim())) {
            return Optional.empty();
        }
        try {
            return Optional.of(ProcessingStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.VALIDATION_ERROR,
                    "processing_status must be one of: all, queued, scored, failed"
            );
        }
    }

    private static Optional<Boolean> parseKnockedOut(String raw) {
        if (raw == null || raw.isBlank() || "all".equalsIgnoreCase(raw.trim())) {
            return Optional.empty();
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized)) {
            return Optional.of(Boolean.TRUE);
        }
        if ("false".equals(normalized)) {
            return Optional.of(Boolean.FALSE);
        }
        throw new ApplicationContractException(
                ApplicationErrorCode.VALIDATION_ERROR,
                "knocked_out must be one of: all, true, false"
        );
    }

    private static List<String> normalizeSkills(List<String> rawSkills) {
        if (rawSkills == null || rawSkills.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String item : rawSkills) {
            if (item == null || item.isBlank()) {
                continue;
            }
            for (String token : item.split(",")) {
                String normalized = SkillAliasNormalizer.normalize(token);
                if (!normalized.isEmpty() && !result.contains(normalized)) {
                    result.add(normalized);
                }
            }
        }
        return List.copyOf(result);
    }
}
