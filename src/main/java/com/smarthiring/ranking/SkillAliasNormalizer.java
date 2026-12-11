package com.smarthiring.ranking;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Normalizes skill names using the minimum canonical alias table required by the API contract.
 */
public final class SkillAliasNormalizer {

    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("js", "javascript"),
            Map.entry("ts", "typescript"),
            Map.entry("k8s", "kubernetes"),
            Map.entry("postgres", "postgresql"),
            Map.entry("node", "nodejs"),
            Map.entry("node.js", "nodejs"),
            Map.entry("nodejs", "nodejs"),
            Map.entry("golang", "go"),
            Map.entry("c#", "csharp"),
            Map.entry("csharp", "csharp")
    );

    private SkillAliasNormalizer() {}

    public static String normalize(String skill) {
        if (skill == null) {
            return "";
        }
        String cleaned = skill.trim().toLowerCase(Locale.ROOT);
        if (cleaned.isEmpty()) {
            return "";
        }
        return ALIASES.getOrDefault(cleaned, cleaned);
    }

    public static Set<String> normalizeAll(Collection<String> skills) {
        if (skills == null || skills.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String skill : skills) {
            String value = normalize(skill);
            if (!value.isEmpty()) {
                normalized.add(value);
            }
        }
        return Set.copyOf(normalized);
    }
}
