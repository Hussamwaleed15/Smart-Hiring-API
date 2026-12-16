package com.smarthiring.ranking;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class JobAnalyticsCalculator {

    private static final List<String> CANONICAL_BUCKETS = List.of(
            "0-10", "10-20", "20-30", "30-40", "40-50",
            "50-60", "60-70", "70-80", "80-90", "90-100"
    );

    private JobAnalyticsCalculator() {
    }

    public static Map<String, Long> canonicalHistogram(Map<String, Long> rawCounts) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (String bucket : CANONICAL_BUCKETS) {
            long val = rawCounts == null ? 0L : Math.max(0L, rawCounts.getOrDefault(bucket, 0L));
            result.put(bucket, val);
        }
        return result;
    }

    public static String bucketForScore(double score) {
        double clamped = Math.max(0.0, Math.min(100.0, score));
        int idx = (int) Math.floor(clamped / 10.0);
        if (idx >= CANONICAL_BUCKETS.size()) {
            idx = CANONICAL_BUCKETS.size() - 1;
        }
        return CANONICAL_BUCKETS.get(idx);
    }

    public static JobStatsResponse.ScorePercentiles computePercentiles(List<Double> scores) {
        if (scores == null || scores.isEmpty()) {
            return new JobStatsResponse.ScorePercentiles(0.0, 0.0, 0.0, 0.0);
        }
        List<Double> sorted = new ArrayList<>(scores);
        Collections.sort(sorted);
        double sum = 0.0;
        for (double s : sorted) {
            sum += s;
        }
        double avg = round(sum / sorted.size(), 2);
        double p50 = round(percentile(sorted, 0.50), 2);
        double p90 = round(percentile(sorted, 0.90), 2);
        double max = round(sorted.get(sorted.size() - 1), 2);
        return new JobStatsResponse.ScorePercentiles(avg, p50, p90, max);
    }

    public static double percentile(List<Double> sortedValues, double p) {
        if (sortedValues == null || sortedValues.isEmpty()) {
            return 0.0;
        }
        if (sortedValues.size() == 1) {
            return sortedValues.get(0);
        }
        double index = p * (sortedValues.size() - 1);
        int lower = (int) Math.floor(index);
        int upper = (int) Math.ceil(index);
        if (lower == upper) {
            return sortedValues.get(lower);
        }
        double weight = index - lower;
        return sortedValues.get(lower) * (1.0 - weight) + sortedValues.get(upper) * weight;
    }

    public static List<JobStatsResponse.SkillCoverageItem> computeSkillCoverage(
            List<String> requiredSkills,
            List<String> niceToHaveSkills,
            Map<String, Long> skillCounts,
            long totalScored
    ) {
        Set<String> allSkills = new LinkedHashSet<>();
        if (requiredSkills != null) {
            for (String s : requiredSkills) {
                String norm = SkillAliasNormalizer.normalize(s);
                if (!norm.isEmpty()) {
                    allSkills.add(norm);
                }
            }
        }
        if (niceToHaveSkills != null) {
            for (String s : niceToHaveSkills) {
                String norm = SkillAliasNormalizer.normalize(s);
                if (!norm.isEmpty()) {
                    allSkills.add(norm);
                }
            }
        }
        List<JobStatsResponse.SkillCoverageItem> items = new ArrayList<>(allSkills.size());
        for (String skill : allSkills) {
            long count = skillCounts == null ? 0L : Math.max(0L, skillCounts.getOrDefault(skill, 0L));
            double fraction = totalScored <= 0L ? 0.0 : round((double) count / totalScored, 4);
            items.add(new JobStatsResponse.SkillCoverageItem(skill, count, fraction));
        }
        return items;
    }

    public static List<JobStatsResponse.MissingSkillItem> computeMostMissingRequired(
            List<String> requiredSkills,
            Map<String, Long> skillCounts,
            long totalScored
    ) {
        if (requiredSkills == null || requiredSkills.isEmpty()) {
            return List.of();
        }
        Set<String> uniqueRequired = new LinkedHashSet<>();
        for (String s : requiredSkills) {
            String norm = SkillAliasNormalizer.normalize(s);
            if (!norm.isEmpty()) {
                uniqueRequired.add(norm);
            }
        }
        List<JobStatsResponse.MissingSkillItem> items = new ArrayList<>(uniqueRequired.size());
        for (String skill : uniqueRequired) {
            long have = skillCounts == null ? 0L : Math.max(0L, skillCounts.getOrDefault(skill, 0L));
            long missing = Math.max(0L, totalScored - have);
            items.add(new JobStatsResponse.MissingSkillItem(skill, missing));
        }
        items.sort(Comparator.comparingLong(JobStatsResponse.MissingSkillItem::missing).reversed()
                .thenComparing(JobStatsResponse.MissingSkillItem::skill));
        return items;
    }

    public static double round(double value, int scale) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).doubleValue();
    }
}
