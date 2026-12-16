package com.smarthiring.applications;

import com.smarthiring.ranking.LeaderboardEntry;

import java.util.Objects;

public final class BlindReviewProjector {

    public static final String BLIND_PREFIX = "Candidate ";

    private BlindReviewProjector() {
    }

    public static String projectDisplayName(String applicationId, String realName, boolean blindReview) {
        if (blindReview) {
            return BLIND_PREFIX + applicationId;
        }
        return realName;
    }

    public static CandidateDto projectCandidateForLeaderboardOrEvent(
            String applicationId,
            CandidateDto candidate,
            boolean blindReview
    ) {
        Objects.requireNonNull(candidate, "candidate must not be null");
        if (!blindReview) {
            return candidate;
        }
        return new CandidateDto(BLIND_PREFIX + applicationId, null, null, null);
    }

    public static LeaderboardEntry projectLeaderboardEntry(LeaderboardEntry entry, boolean blindReview) {
        Objects.requireNonNull(entry, "entry must not be null");
        if (!blindReview) {
            return entry;
        }
        return new LeaderboardEntry(
                entry.rank(),
                entry.applicationId(),
                BLIND_PREFIX + entry.applicationId(),
                entry.score(),
                entry.decision(),
                entry.scoredVersion(),
                entry.breakdown(),
                entry.matchedSkills(),
                entry.missingSkills()
        );
    }

    public static ApplicationViewResponse projectRecruiterDetailView(ApplicationViewResponse view) {
        return Objects.requireNonNull(view, "view must not be null");
    }
}
