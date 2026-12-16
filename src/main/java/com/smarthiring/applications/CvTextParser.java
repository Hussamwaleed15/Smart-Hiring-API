package com.smarthiring.applications;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CvTextParser {
    private static final Map<String, String> BUILTIN_ALIASES = Map.ofEntries(
            Map.entry("js", "javascript"),
            Map.entry("javascript", "javascript"),
            Map.entry("ts", "typescript"),
            Map.entry("typescript", "typescript"),
            Map.entry("k8s", "kubernetes"),
            Map.entry("kubernetes", "kubernetes"),
            Map.entry("postgres", "postgresql"),
            Map.entry("postgresql", "postgresql"),
            Map.entry("node", "nodejs"),
            Map.entry("node.js", "nodejs"),
            Map.entry("nodejs", "nodejs"),
            Map.entry("golang", "go"),
            Map.entry("go", "go"),
            Map.entry("c#", "csharp"),
            Map.entry("csharp", "csharp"),
            Map.entry("python", "python"),
            Map.entry("java", "java"),
            Map.entry("spring", "spring"),
            Map.entry("spring boot", "spring boot"),
            Map.entry("kafka", "kafka"),
            Map.entry("redis", "redis"),
            Map.entry("docker", "docker"),
            Map.entry("sql", "sql"),
            Map.entry("react", "react"),
            Map.entry("aws", "aws"),
            Map.entry("linux", "linux"),
            Map.entry("git", "git"),
            Map.entry("c++", "c++"),
            Map.entry("graphql", "graphql"),
            Map.entry("mongodb", "mongodb")
    );

    private static final Pattern YEARS_DIRECT_PATTERN = Pattern.compile(
            "(?i)(?<![a-z0-9.])(\\d{1,2}(?:\\.\\d)?)\\s*\\+?\\s*(?:years?|yrs?)\\b"
    );

    private static final Pattern EXPERIENCE_PREFIX_PATTERN = Pattern.compile(
            "(?i)(?:experience|exp)\\s*[:\\-]\\s*(\\d{1,2}(?:\\.\\d)?)\\s*\\+?\\s*(?:years?|yrs?)?"
    );

    private static final Pattern PHD_PATTERN = Pattern.compile(
            "(?i)(?:\\bph\\.?\\s*d\\.?\\b|\\bdoctorate\\b|\\bdoctor\\s+of\\s+philosophy\\b)"
    );

    private static final Pattern MASTER_PATTERN = Pattern.compile(
            "(?i)(?:\\bmaster(?:'s)?\\b|\\bm\\.?\\s*sc\\.?\\b|\\bm\\.?\\s*s\\.?\\b|\\bmba\\b|\\bm\\.?\\s*eng\\.?\\b)"
    );

    private static final Pattern BACHELOR_PATTERN = Pattern.compile(
            "(?i)(?:\\bbachelor(?:'s)?\\b|\\bb\\.?\\s*sc\\.?\\b|\\bb\\.?\\s*s\\.?\\b|\\bb\\.?\\s*eng\\.?\\b|\\bb\\.?\\s*a\\.?\\b)"
    );

    private static final Pattern HIGH_SCHOOL_PATTERN = Pattern.compile(
            "(?i)(?:\\bhigh\\s+school\\b|\\bsecondary\\s+school\\b|\\bged\\b)"
    );

    public ExtractedCvData parse(String cvText) {
        return parse(cvText, List.of());
    }

    public ExtractedCvData parse(String cvText, Collection<String> jobSkills) {
        if (cvText == null || cvText.isBlank()) {
            return ExtractedCvData.EMPTY;
        }
        List<String> skills = extractSkills(cvText, jobSkills);
        BigDecimal years = extractYearsExperience(cvText);
        EducationLevel education = extractEducation(cvText);
        return new ExtractedCvData(skills, years, education);
    }

    public List<String> extractSkills(String cvText, Collection<String> jobSkills) {
        if (cvText == null || cvText.isBlank()) {
            return List.of();
        }
        String lowerText = cvText.toLowerCase(Locale.ROOT);
        Set<String> candidates = new LinkedHashSet<>(BUILTIN_ALIASES.keySet());
        if (jobSkills != null) {
            for (String skill : jobSkills) {
                if (skill != null && !skill.isBlank()) {
                    candidates.add(skill.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        Set<String> matched = new LinkedHashSet<>();
        for (String term : candidates) {
            if (containsWholeSkill(lowerText, term)) {
                String canonical = BUILTIN_ALIASES.getOrDefault(term, term);
                matched.add(canonical);
            }
        }
        return new ArrayList<>(matched);
    }

    public BigDecimal extractYearsExperience(String cvText) {
        if (cvText == null || cvText.isBlank()) {
            return BigDecimal.ZERO;
        }
        BigDecimal best = null;
        best = maxYearsFromMatcher(YEARS_DIRECT_PATTERN.matcher(cvText), best);
        best = maxYearsFromMatcher(EXPERIENCE_PREFIX_PATTERN.matcher(cvText), best);
        if (best == null) {
            return BigDecimal.ZERO;
        }
        if (best.compareTo(ApplicationLimits.MAX_YEARS_EXPERIENCE) > 0) {
            return ApplicationLimits.MAX_YEARS_EXPERIENCE;
        }
        if (best.compareTo(ApplicationLimits.MIN_YEARS_EXPERIENCE) < 0) {
            return BigDecimal.ZERO;
        }
        return best.stripTrailingZeros().scale() < 0 ? best.setScale(0, RoundingMode.HALF_UP) : best;
    }

    public EducationLevel extractEducation(String cvText) {
        if (cvText == null || cvText.isBlank()) {
            return EducationLevel.NONE;
        }
        if (PHD_PATTERN.matcher(cvText).find()) {
            return EducationLevel.PHD;
        }
        if (MASTER_PATTERN.matcher(cvText).find()) {
            return EducationLevel.MASTER;
        }
        if (BACHELOR_PATTERN.matcher(cvText).find()) {
            return EducationLevel.BACHELOR;
        }
        if (HIGH_SCHOOL_PATTERN.matcher(cvText).find()) {
            return EducationLevel.HIGH_SCHOOL;
        }
        return EducationLevel.NONE;
    }

    private BigDecimal maxYearsFromMatcher(Matcher matcher, BigDecimal currentMax) {
        BigDecimal best = currentMax;
        while (matcher.find()) {
            try {
                BigDecimal value = new BigDecimal(matcher.group(1));
                if (value.compareTo(BigDecimal.ZERO) >= 0 && value.compareTo(new BigDecimal("60")) <= 0) {
                    if (best == null || value.compareTo(best) > 0) {
                        best = value;
                    }
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return best;
    }

    private boolean containsWholeSkill(String lowerText, String term) {
        if (term.isEmpty()) {
            return false;
        }
        String regex = "(?<![a-z0-9_+#])(?<!\\.)" + Pattern.quote(term) + "(?![a-z0-9_+#])(?!\\.[a-z0-9])";
        return Pattern.compile(regex).matcher(lowerText).find();
    }
}
