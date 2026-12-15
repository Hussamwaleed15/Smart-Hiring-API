package com.smarthiring.ranking;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;

/**
 * Lossless fixed-width lexicographical encoding for exact leaderboard ordering:
 * {@code score DESC, applied_at ASC, application_id ASC}.
 *
 * <p>All members are stored in a Redis Sorted Set with constant score {@code 0.0},
 * causing Redis to sort members strictly by unsigned byte order without IEEE 754
 * 53-bit {@code double} precision loss.
 *
 * <p>Format: {@code <invScore:5>:<shiftedEpochSeconds:12><nanos:9>:<applicationId>}
 */
public final class LeaderboardKeyCodec {

    public static final int MAX_SCORE_BASIS_POINTS = 10_000;
    public static final long EPOCH_OFFSET_SECONDS = 100_000_000_000L;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final int PREFIX_LENGTH = 5 + 1 + 21 + 1;

    private LeaderboardKeyCodec() {}

    public static String encode(BigDecimal score, Instant appliedAt, String applicationId) {
        Objects.requireNonNull(score, "score must not be null");
        Objects.requireNonNull(appliedAt, "appliedAt must not be null");
        if (applicationId == null || applicationId.isBlank()) {
            throw new IllegalArgumentException("applicationId must not be blank");
        }

        int basisPoints = toBasisPoints(score);
        int invertedScore = MAX_SCORE_BASIS_POINTS - basisPoints;

        long shiftedSeconds = Math.addExact(appliedAt.getEpochSecond(), EPOCH_OFFSET_SECONDS);
        if (shiftedSeconds < 0 || shiftedSeconds > 999_999_999_999L) {
            throw new IllegalArgumentException("appliedAt out of supported range: " + appliedAt);
        }
        int nanos = appliedAt.getNano();

        return String.format("%05d:%012d%09d:%s", invertedScore, shiftedSeconds, nanos, applicationId);
    }

    public static String encode(double score, Instant appliedAt, String applicationId) {
        return encode(BigDecimal.valueOf(score), appliedAt, applicationId);
    }

    public static int toBasisPoints(BigDecimal score) {
        BigDecimal scaled = score.setScale(2, RoundingMode.HALF_UP);
        int basisPoints = scaled.multiply(HUNDRED).intValueExact();
        if (basisPoints < 0 || basisPoints > MAX_SCORE_BASIS_POINTS) {
            throw new IllegalArgumentException("score must be between 0.00 and 100.00, got: " + score);
        }
        return basisPoints;
    }

    /**
     * Returns an exclusive lexicographical upper bound for Redis {@code ZRANGEBYLEX}
     * matching all members with {@code score >= minScore}.
     */
    public static String exclusiveUpperBoundForMinScore(BigDecimal minScore) {
        Objects.requireNonNull(minScore, "minScore must not be null");
        BigDecimal clamped = minScore.max(BigDecimal.ZERO).min(HUNDRED);
        int minBasisPoints = clamped.multiply(HUNDRED).setScale(0, RoundingMode.CEILING).intValueExact();
        int maxInvertedScore = MAX_SCORE_BASIS_POINTS - minBasisPoints;
        return String.format("%05d:", maxInvertedScore + 1);
    }

    public static String extractApplicationId(String member) {
        if (member == null || member.length() <= PREFIX_LENGTH || member.charAt(5) != ':' || member.charAt(27) != ':') {
            throw new IllegalArgumentException("Invalid encoded leaderboard member: " + member);
        }
        return member.substring(PREFIX_LENGTH);
    }

    public static BigDecimal extractScore(String member) {
        if (member == null || member.length() <= PREFIX_LENGTH || member.charAt(5) != ':') {
            throw new IllegalArgumentException("Invalid encoded leaderboard member: " + member);
        }
        int invertedScore = Integer.parseInt(member.substring(0, 5));
        int basisPoints = MAX_SCORE_BASIS_POINTS - invertedScore;
        return BigDecimal.valueOf(basisPoints, 2);
    }

    public static Instant extractAppliedAt(String member) {
        if (member == null || member.length() <= PREFIX_LENGTH || member.charAt(5) != ':' || member.charAt(27) != ':') {
            throw new IllegalArgumentException("Invalid encoded leaderboard member: " + member);
        }
        long shiftedSeconds = Long.parseLong(member.substring(6, 18));
        int nanos = Integer.parseInt(member.substring(18, 27));
        return Instant.ofEpochSecond(shiftedSeconds - EPOCH_OFFSET_SECONDS, nanos);
    }
}
