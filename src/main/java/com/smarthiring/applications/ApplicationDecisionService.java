package com.smarthiring.applications;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

public class ApplicationDecisionService {

    private static final int MAX_NOTE_LENGTH = 2000;

    private final ApplicationDecisionRepository repository;
    private final DecisionChangePublisher changePublisher;
    private final Clock clock;

    public ApplicationDecisionService(
            ApplicationDecisionRepository repository,
            DecisionChangePublisher changePublisher,
            Clock clock
    ) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.changePublisher = changePublisher;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    public UpdateDecisionResponse updateDecision(String applicationId, UpdateDecisionRequest request) {
        if (applicationId == null || applicationId.isBlank()) {
            throw new DecisionContractException(404, "APPLICATION_NOT_FOUND", "application not found");
        }
        if (request == null || request.decision() == null || request.decision().isBlank()) {
            throw new DecisionContractException(
                    422,
                    "INVALID_DECISION",
                    "decision must be one of: NEW, SHORTLISTED, REJECTED, HIRED"
            );
        }
        ApplicationDecision parsedDecision = parseDecision(request.decision());
        String normalizedNote = normalizeNote(request.note());

        ApplicationDecisionRepository.DecisionTarget target = repository
                .updateDecision(applicationId, parsedDecision, normalizedNote)
                .orElseThrow(() -> new DecisionContractException(
                        404,
                        "APPLICATION_NOT_FOUND",
                        "application not found: " + applicationId
                ));

        Instant now = Instant.now(clock);
        java.util.OptionalLong appended = changePublisher != null
                ? changePublisher.appendAtomically(target.jobId(), applicationId, parsedDecision, now)
                : java.util.OptionalLong.empty();
        if (appended.isPresent()) {
            // Already in the Redis feed and published; store it durably under the same number.
            repository.recordDecisionChange(target.jobId(), applicationId, parsedDecision, now, appended.getAsLong());
        } else {
            java.util.OptionalLong reserved = changePublisher != null
                    ? changePublisher.reserveSeq(target.jobId())
                    : java.util.OptionalLong.empty();
            long seq = repository.recordDecisionChange(target.jobId(), applicationId, parsedDecision, now,
                    reserved.isPresent() ? reserved.getAsLong() : null);
            if (changePublisher != null) {
                changePublisher.syncDecisionAndPublish(target.jobId(), applicationId, parsedDecision, seq, now);
            }
        }

        return UpdateDecisionResponse.updated(applicationId, parsedDecision);
    }

    private static ApplicationDecision parseDecision(String raw) {
        try {
            return ApplicationDecision.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new DecisionContractException(
                    422,
                    "INVALID_DECISION",
                    "decision must be one of: NEW, SHORTLISTED, REJECTED, HIRED"
            );
        }
    }

    private static String normalizeNote(String note) {
        if (note == null) {
            return null;
        }
        String trimmed = note.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_NOTE_LENGTH) {
            throw new DecisionContractException(
                    422,
                    "INVALID_DECISION",
                    "note must not exceed " + MAX_NOTE_LENGTH + " characters"
            );
        }
        return trimmed;
    }
}
