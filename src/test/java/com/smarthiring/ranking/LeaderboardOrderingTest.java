package com.smarthiring.ranking;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LeaderboardOrderingTest {

    @Test
    void ordersByScoreDescendingThenFullTimestampAscendingThenApplicationIdAscending() {
        RankedApplicationRecord laterTimestamp = record("app-a", "90.00", "2026-12-10T10:00:01Z");
        RankedApplicationRecord sameTimeHigherId = record("app-z", "90.00", "2026-12-10T10:00:00.123456Z");
        RankedApplicationRecord sameTimeLowerId = record("app-a", "90.00", "2026-12-10T10:00:00.123456Z");
        RankedApplicationRecord earlierFraction = record("app-m", "90.00", "2026-12-10T10:00:00.123455Z");
        RankedApplicationRecord higherScore = record("app-low", "90.01", "2026-12-10T10:05:00Z");
        RankedApplicationRecord lowerScore = record("app-first", "89.99", "2026-12-10T09:00:00Z");

        List<RankedApplicationRecord> ordered = List.of(
                higherScore,
                laterTimestamp,
                sameTimeHigherId,
                sameTimeLowerId,
                earlierFraction,
                lowerScore
        ).stream().sorted(LeaderboardOrdering.COMPARATOR).toList();

        assertEquals(
                List.of(higherScore, earlierFraction, sameTimeLowerId, sameTimeHigherId, laterTimestamp, lowerScore),
                ordered
        );
    }

    @Test
    void comparatorUsesTimestampPrecisionBeyondWholeSeconds() {
        RankedApplicationRecord laterWithinSecond = record("app-1", "75.00", "2026-12-10T10:00:00.900000Z");
        RankedApplicationRecord earlierWithinSecond = record("app-2", "75.00", "2026-12-10T10:00:00.100000Z");

        assertEquals(
                List.of("app-2", "app-1"),
                List.of(laterWithinSecond, earlierWithinSecond).stream()
                        .sorted(LeaderboardOrdering.COMPARATOR)
                        .map(RankedApplicationRecord::applicationId)
                        .toList()
        );
    }

    @Test
    void filteringAfterRankAssignmentPreservesPositionsInTheFullBoard() {
        RankedApplicationRecord first = record("app-1", "99.00", "2026-12-10T10:00:00Z");
        RankedApplicationRecord second = new RankedApplicationRecord(
                "app-2", 2001L, "Candidate app-2", new BigDecimal("95.00"),
                Instant.parse("2026-12-10T10:00:00Z"), Decision.SHORTLISTED, 1, false,
                Set.of(), null, List.of(), List.of()
        );
        RankedApplicationRecord third = record("app-3", "90.00", "2026-12-10T10:00:00Z");

        List<LeaderboardOrdering.RankedRecord> filtered = LeaderboardOrdering
                .sortAndAssignRanks(List.of(third, second, first)).stream()
                .filter(candidate -> candidate.record().decision() == Decision.NEW)
                .toList();

        assertEquals(List.of(1, 3), filtered.stream().map(LeaderboardOrdering.RankedRecord::rank).toList());
        assertEquals(List.of(first, third), filtered.stream().map(LeaderboardOrdering.RankedRecord::record).toList());
    }

    @Test
    void rejectsScoresOutsideTheContractRange() {
        assertThrows(IllegalArgumentException.class, () -> record("too-high", "100.01", "2026-12-10T10:00:00Z"));
        assertThrows(IllegalArgumentException.class, () -> record("negative", "-0.01", "2026-12-10T10:00:00Z"));
    }

    private static RankedApplicationRecord record(String id, String score, String appliedAt) {
        return new RankedApplicationRecord(
                id,
                2001L,
                "Candidate " + id,
                new BigDecimal(score),
                Instant.parse(appliedAt),
                Decision.NEW,
                1,
                false,
                Set.of(),
                null,
                List.of(),
                List.of()
        );
    }
}
