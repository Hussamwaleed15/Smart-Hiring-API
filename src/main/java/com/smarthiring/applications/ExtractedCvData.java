package com.smarthiring.applications;

import java.math.BigDecimal;
import java.util.List;

/**
 * Fallback candidate attributes extracted from CV text (supplied by later CV parsing stages).
 */
public record ExtractedCvData(
        List<String> skills,
        BigDecimal yearsExperience,
        EducationLevel education
) {
    public static final ExtractedCvData EMPTY = new ExtractedCvData(List.of(), BigDecimal.ZERO, EducationLevel.NONE);
}
