package com.smarthiring.ranking;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * The single application-side definition of the official leaderboard order:
 * score descending, applied timestamp ascending, then application id ascending.
 */
public final class LeaderboardOrdering {

    public static final Comparator<RankedApplicationRecord> COMPARATOR =
            Comparator.comparing(RankedApplicationRecord::score, Comparator.reverseOrder())
                    .thenComparing(RankedApplicationRecord::appliedAt)
                    .thenComparing(RankedApplicationRecord::applicationId);

    private LeaderboardOrdering() {}

    /**
     * Sorts a complete ranked candidate set and assigns global 1-based ranks.
     * Callers must apply presentation filters after this method if the API's
     * {@code rank} field is expected to remain the position in the full board.
     */
    public static List<RankedRecord> sortAndAssignRanks(Collection<RankedApplicationRecord> records) {
        Objects.requireNonNull(records, "records must not be null");
        List<RankedApplicationRecord> sorted = new ArrayList<>(records);
        sorted.sort(COMPARATOR);

        List<RankedRecord> ranked = new ArrayList<>(sorted.size());
        for (int i = 0; i < sorted.size(); i++) {
            ranked.add(new RankedRecord(sorted.get(i), i + 1));
        }
        return List.copyOf(ranked);
    }

    public record RankedRecord(RankedApplicationRecord record, int rank) {
        public RankedRecord {
            Objects.requireNonNull(record, "record must not be null");
            if (rank < 1) {
                throw new IllegalArgumentException("rank must be >= 1");
            }
        }
    }
}
