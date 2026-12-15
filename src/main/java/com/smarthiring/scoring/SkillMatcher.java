package com.smarthiring.scoring;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure, deterministic weighted skill matcher following the Smart Hiring API v1 scoring contract:
 * <ul>
 *   <li>{@code required_fraction = sum(matched required weights) / sum(all required weights)}</li>
 *   <li>{@code nice_fraction = matched nice-to-have / all nice-to-have}</li>
 *   <li>{@code skills = 0.85 * required_fraction + 0.15 * nice_fraction} when nice-to-have skills exist,
 *       otherwise {@code skills = required_fraction}.</li>
 * </ul>
 */
public final class SkillMatcher {

    private static final double REQUIRED_COMPONENT_WEIGHT = 0.85;
    private static final double NICE_COMPONENT_WEIGHT = 0.15;

    private SkillMatcher() {
    }

    public static SkillMatchResult match(
            Collection<RequiredSkill> requiredSkills,
            Collection<String> niceToHaveSkills,
            Collection<String> candidateSkills
    ) {
        Set<String> normalizedCandidate = SkillNormalizer.normalizeAll(candidateSkills);

        // Deduplicate required skills by canonical name (preserving order; keeping max weight and OR mustHave)
        Map<String, RequiredSkill> deduplicatedRequired = new LinkedHashMap<>();
        if (requiredSkills != null) {
            for (RequiredSkill req : requiredSkills) {
                if (req == null) {
                    continue;
                }
                deduplicatedRequired.merge(
                        req.name(),
                        req,
                        (existing, incoming) -> new RequiredSkill(
                                existing.name(),
                                Math.max(existing.weight(), incoming.weight()),
                                existing.mustHave() || incoming.mustHave()
                        )
                );
            }
        }

        // Normalize nice-to-have skills and exclude any already listed in requiredSkills
        Set<String> deduplicatedNice = new LinkedHashSet<>(SkillNormalizer.normalizeAll(niceToHaveSkills));
        deduplicatedNice.removeAll(deduplicatedRequired.keySet());

        List<String> matched = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        List<String> missingMustHave = new ArrayList<>();

        int totalRequiredWeight = 0;
        int matchedRequiredWeight = 0;

        for (RequiredSkill req : deduplicatedRequired.values()) {
            totalRequiredWeight += req.weight();
            if (normalizedCandidate.contains(req.name())) {
                matchedRequiredWeight += req.weight();
                matched.add(req.name());
            } else {
                missing.add(req.name());
                if (req.mustHave()) {
                    missingMustHave.add(req.name());
                }
            }
        }

        int totalNiceCount = deduplicatedNice.size();
        int matchedNiceCount = 0;
        for (String nice : deduplicatedNice) {
            if (normalizedCandidate.contains(nice)) {
                matchedNiceCount++;
                matched.add(nice);
            } else {
                missing.add(nice);
            }
        }

        double requiredFraction = totalRequiredWeight == 0
                ? 0.0
                : (double) matchedRequiredWeight / totalRequiredWeight;
        double niceFraction = totalNiceCount == 0
                ? 0.0
                : (double) matchedNiceCount / totalNiceCount;

        double skillScore = totalNiceCount == 0
                ? requiredFraction
                : (REQUIRED_COMPONENT_WEIGHT * requiredFraction) + (NICE_COMPONENT_WEIGHT * niceFraction);

        return new SkillMatchResult(
                requiredFraction,
                niceFraction,
                skillScore,
                matched,
                missing,
                missingMustHave
        );
    }
}
