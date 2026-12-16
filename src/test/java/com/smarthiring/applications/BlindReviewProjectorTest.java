package com.smarthiring.applications;

import com.smarthiring.ranking.Decision;
import com.smarthiring.ranking.LeaderboardEntry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BlindReviewProjectorTest {

    @Test
    void masksLeaderboardEntryNameWhenBlindReviewIsEnabled() {
        LeaderboardEntry entry = new LeaderboardEntry(
                1,
                "run1-2001-000042",
                "Nour Adel",
                95.5,
                Decision.SHORTLISTED,
                1,
                null,
                null,
                null
        );

        LeaderboardEntry masked = BlindReviewProjector.projectLeaderboardEntry(entry, true);
        LeaderboardEntry visible = BlindReviewProjector.projectLeaderboardEntry(entry, false);

        assertEquals("Candidate run1-2001-000042", masked.name());
        assertEquals(entry.score(), masked.score());
        assertEquals(entry.rank(), masked.rank());
        assertEquals("Nour Adel", visible.name());
    }

    @Test
    void stripsEmailAndPhoneForBlindChannelsWhileKeepingRecruiterDetailFull() {
        CandidateDto full = new CandidateDto("Sara Ali", "sara@example.com", "+201000000001", "Cairo");

        CandidateDto blinded = BlindReviewProjector.projectCandidateForLeaderboardOrEvent("app-7", full, true);
        assertEquals("Candidate app-7", blinded.name());
        assertNull(blinded.email());
        assertNull(blinded.phone());
        assertNull(blinded.location());

        ApplicationViewResponse view = new ApplicationViewResponse(
                "app-7",
                2001L,
                full,
                List.of("python"),
                new BigDecimal("4.0"),
                EducationLevel.BACHELOR,
                ProcessingStatus.SCORED,
                new BigDecimal("88.00"),
                2,
                null,
                List.of("python"),
                List.of(),
                false,
                ApplicationDecision.NEW,
                1,
                1,
                Instant.parse("2026-12-16T09:00:00Z"),
                Instant.parse("2026-12-16T09:00:05Z")
        );
        ApplicationViewResponse recruiterView = BlindReviewProjector.projectRecruiterDetailView(view);
        assertEquals("Sara Ali", recruiterView.candidate().name());
        assertEquals("sara@example.com", recruiterView.candidate().email());
    }
}
