package com.smarthiring.ranking;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LeaderboardKeyCodecTest {

    @Test
    void encodesAllThreeTieBreakersInExactLexicographicalOrder() {
        Instant t1 = Instant.parse("2026-12-10T10:00:00.000000001Z");
        Instant t2 = Instant.parse("2026-12-10T10:00:00.000000002Z");
        Instant t3 = Instant.parse("2026-12-10T10:00:01.000000000Z");

        String kMaxScore = LeaderboardKeyCodec.encode(new BigDecimal("100.00"), t3, "app-z");
        String kScore9555 = LeaderboardKeyCodec.encode(new BigDecimal("95.55"), t3, "app-z");
        String kTieTimeEarlierNano = LeaderboardKeyCodec.encode(new BigDecimal("95.54"), t1, "app-z");
        String kTieTimeLaterNanoIdA = LeaderboardKeyCodec.encode(new BigDecimal("95.54"), t2, "app-a");
        String kTieTimeLaterNanoIdB = LeaderboardKeyCodec.encode(new BigDecimal("95.54"), t2, "app-b");
        String kZeroScore = LeaderboardKeyCodec.encode(BigDecimal.ZERO, t1, "app-0");

        List<String> keys = new ArrayList<>(List.of(
                kZeroScore,
                kTieTimeLaterNanoIdB,
                kScore9555,
                kTieTimeLaterNanoIdA,
                kMaxScore,
                kTieTimeEarlierNano
        ));
        Collections.sort(keys);

        assertEquals(
                List.of(
                        kMaxScore,
                        kScore9555,
                        kTieTimeEarlierNano,
                        kTieTimeLaterNanoIdA,
                        kTieTimeLaterNanoIdB,
                        kZeroScore
                ),
                keys
        );
    }

    @Test
    void provesWhyCompositeDoubleLosesPrecisionOnNanosecondAndIdTies() {
        Instant t1 = Instant.parse("2026-12-10T10:00:00.000000001Z");
        Instant t2 = Instant.parse("2026-12-10T10:00:00.000000002Z");

        double d1 = RedisLeaderboardRepository.computeCompositeScore(new BigDecimal("95.50"), t1);
        double d2 = RedisLeaderboardRepository.computeCompositeScore(new BigDecimal("95.50"), t2);
        assertEquals(d1, d2, "Double composite score collides within the same second");

        String lex1 = LeaderboardKeyCodec.encode(new BigDecimal("95.50"), t1, "app-z");
        String lex2 = LeaderboardKeyCodec.encode(new BigDecimal("95.50"), t2, "app-a");
        assertTrue(lex1.compareTo(lex2) < 0, "Lex codec preserves nanosecond tie-breaking");
    }

    @Test
    void roundTripsScoreAppliedAtAndApplicationIdIncludingColons() {
        Instant appliedAt = Instant.parse("2026-12-10T08:15:30.123456789Z");
        String appId = "run1:2001:000042";
        BigDecimal score = new BigDecimal("71.50");

        String encoded = LeaderboardKeyCodec.encode(score, appliedAt, appId);

        assertEquals(score, LeaderboardKeyCodec.extractScore(encoded));
        assertEquals(appliedAt, LeaderboardKeyCodec.extractAppliedAt(encoded));
        assertEquals(appId, LeaderboardKeyCodec.extractApplicationId(encoded));
    }

    @Test
    void minScoreUpperBoundSeparatesExactBoundary() {
        Instant t = Instant.parse("2026-12-10T10:00:00Z");
        String bound = LeaderboardKeyCodec.exclusiveUpperBoundForMinScore(new BigDecimal("71.55"));

        String atBoundary = LeaderboardKeyCodec.encode(new BigDecimal("71.55"), t, "zzz");
        String belowBoundary = LeaderboardKeyCodec.encode(new BigDecimal("71.54"), t, "000");

        assertTrue(atBoundary.compareTo(bound) < 0);
        assertTrue(belowBoundary.compareTo(bound) >= 0);
    }
}
