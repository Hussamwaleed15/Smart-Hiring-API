package com.smarthiring.scoring;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic skill name normalizer implementing the Smart Hiring API v1 alias contract.
 * Normalization is always exact (lower-case, trimmed, then alias-mapped) — never substring based.
 */
public final class SkillNormalizer {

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

    private SkillNormalizer() {
    }

    /**
     * Normalizes a single raw skill string to its canonical lower-case form.
     * Returns an empty string if {@code rawSkill} is null or blank.
     */
    public static String normalize(String rawSkill) {
        if (rawSkill == null) {
            return "";
        }
        String trimmed = rawSkill.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            return "";
        }
        return ALIASES.getOrDefault(trimmed, trimmed);
    }

    /**
     * Normalizes and deduplicates a collection of raw skills while preserving deterministic order.
     * Null or blank entries are ignored.
     */
    public static Set<String> normalizeAll(Collection<String> rawSkills) {
        if (rawSkills == null || rawSkills.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String raw : rawSkills) {
            String canonical = normalize(raw);
            if (!canonical.isEmpty()) {
                normalized.add(canonical);
            }
        }
        return Set.copyOf(normalized);
    }

    /**
     * Returns an unmodifiable view of the canonical alias map.
     */
    public static Map<String, String> aliasTable() {
        return ALIASES;
    }
}
