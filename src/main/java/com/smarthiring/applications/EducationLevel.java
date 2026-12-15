package com.smarthiring.applications;

import java.util.Optional;

/**
 * Contract education levels with their numeric hierarchy.
 */
public enum EducationLevel {
    NONE(0),
    HIGH_SCHOOL(1),
    BACHELOR(2),
    MASTER(3),
    PHD(4);

    private final int level;

    EducationLevel(int level) {
        this.level = level;
    }

    public int level() {
        return level;
    }

    public static Optional<EducationLevel> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(EducationLevel.valueOf(raw));
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }
}
