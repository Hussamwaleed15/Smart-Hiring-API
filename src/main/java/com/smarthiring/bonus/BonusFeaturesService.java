package com.smarthiring.bonus;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class BonusFeaturesService {

    private static final Set<String> ALLOWED_WEBHOOK_EVENTS = Set.of(
            "TOP_CHANGED", "DECISION_CHANGED", "RESCORE_COMPLETED", "JOB_CLOSED"
    );
    private static final Set<String> ALLOWED_INTERVIEW_STATUSES = Set.of(
            "SCHEDULED", "COMPLETED", "CANCELLED"
    );

    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<Long, CopyOnWriteArrayList<WebhookSubscription>> webhooksByJob = new ConcurrentHashMap<>();
    private final Map<String, CopyOnWriteArrayList<InterviewSlot>> interviewsByApp = new ConcurrentHashMap<>();
    private final Map<String, InterviewSlot> interviewsById = new ConcurrentHashMap<>();
    private final Map<String, CandidateStatusSnapshot> statusByToken = new ConcurrentHashMap<>();

    public WebhookSubscription registerWebhook(long jobId, String url, List<String> events) {
        if (jobId <= 0L) {
            throw new IllegalArgumentException("job_id must be positive");
        }
        validateWebhookUrl(url);
        List<String> normalizedEvents = normalizeEvents(events);
        WebhookSubscription sub = new WebhookSubscription(
                "wh-" + UUID.randomUUID().toString().substring(0, 8),
                jobId,
                url.trim(),
                normalizedEvents,
                Instant.now()
        );
        webhooksByJob.computeIfAbsent(jobId, ignored -> new CopyOnWriteArrayList<>()).add(sub);
        return sub;
    }

    public List<WebhookSubscription> listWebhooks(long jobId) {
        CopyOnWriteArrayList<WebhookSubscription> list = webhooksByJob.get(jobId);
        return list == null ? List.of() : List.copyOf(list);
    }

    public boolean deleteWebhook(long jobId, String webhookId) {
        CopyOnWriteArrayList<WebhookSubscription> list = webhooksByJob.get(jobId);
        if (list == null) {
            return false;
        }
        return list.removeIf(item -> item.webhookId().equals(webhookId));
    }

    public InterviewSlot scheduleInterview(
            String applicationId,
            String interviewer,
            Instant scheduledAt,
            String meetingLink,
            String notes
    ) {
        if (applicationId == null || applicationId.isBlank()) {
            throw new IllegalArgumentException("application_id must not be blank");
        }
        if (interviewer == null || interviewer.isBlank()) {
            throw new IllegalArgumentException("interviewer must not be blank");
        }
        if (scheduledAt == null) {
            throw new IllegalArgumentException("scheduled_at must not be null");
        }
        InterviewSlot slot = new InterviewSlot(
                "int-" + UUID.randomUUID().toString().substring(0, 8),
                applicationId.trim(),
                interviewer.trim(),
                scheduledAt,
                meetingLink == null ? "" : meetingLink.trim(),
                notes == null ? "" : notes.trim(),
                "SCHEDULED",
                Instant.now()
        );
        interviewsByApp.computeIfAbsent(slot.applicationId(), ignored -> new CopyOnWriteArrayList<>()).add(slot);
        interviewsById.put(slot.interviewId(), slot);
        return slot;
    }

    public List<InterviewSlot> listInterviews(String applicationId) {
        CopyOnWriteArrayList<InterviewSlot> list = interviewsByApp.get(applicationId);
        return list == null ? List.of() : List.copyOf(list);
    }

    public Optional<InterviewSlot> updateInterviewStatus(String interviewId, String status) {
        if (status == null || status.isBlank()) {
            throw new IllegalArgumentException("status must not be blank");
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_INTERVIEW_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("status must be SCHEDULED, COMPLETED, or CANCELLED");
        }
        InterviewSlot existing = interviewsById.get(interviewId);
        if (existing == null) {
            return Optional.empty();
        }
        InterviewSlot updated = new InterviewSlot(
                existing.interviewId(),
                existing.applicationId(),
                existing.interviewer(),
                existing.scheduledAt(),
                existing.meetingLink(),
                existing.notes(),
                normalized,
                existing.createdAt()
        );
        interviewsById.put(interviewId, updated);
        CopyOnWriteArrayList<InterviewSlot> list = interviewsByApp.get(existing.applicationId());
        if (list != null) {
            list.removeIf(item -> item.interviewId().equals(interviewId));
            list.add(updated);
        }
        return Optional.of(updated);
    }

    public StatusTokenIssued issueCandidateStatusToken(
            String applicationId,
            long jobId,
            String processingStatus,
            String decision
    ) {
        if (applicationId == null || applicationId.isBlank()) {
            throw new IllegalArgumentException("application_id must not be blank");
        }
        byte[] bytes = new byte[24];
        secureRandom.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = Instant.now();
        CandidateStatusSnapshot snapshot = new CandidateStatusSnapshot(
                applicationId.trim(),
                jobId,
                processingStatus == null ? "QUEUED" : processingStatus,
                decision == null ? "NEW" : decision,
                now
        );
        statusByToken.put(token, snapshot);
        return new StatusTokenIssued(token, applicationId.trim(), "/api/v1/bonus/candidate-status/" + token, now);
    }

    public Optional<CandidateStatusSnapshot> lookupCandidateStatus(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(statusByToken.get(token.trim()));
    }

    private static void validateWebhookUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("url must not be blank");
        }
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("url must be a valid HTTP/HTTPS URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) || uri.getHost() == null) {
            throw new IllegalArgumentException("url must use http or https with a valid host");
        }
    }

    private static List<String> normalizeEvents(List<String> events) {
        if (events == null || events.isEmpty()) {
            return List.of("TOP_CHANGED");
        }
        List<String> out = new ArrayList<>();
        for (String ev : events) {
            if (ev == null || ev.isBlank()) {
                continue;
            }
            String norm = ev.trim().toUpperCase(Locale.ROOT);
            if (!ALLOWED_WEBHOOK_EVENTS.contains(norm)) {
                throw new IllegalArgumentException("unsupported webhook event: " + ev);
            }
            if (!out.contains(norm)) {
                out.add(norm);
            }
        }
        return out.isEmpty() ? List.of("TOP_CHANGED") : List.copyOf(out);
    }

    public record WebhookSubscription(
            @JsonProperty("webhook_id") String webhookId,
            @JsonProperty("job_id") long jobId,
            String url,
            List<String> events,
            @JsonProperty("created_at") Instant createdAt
    ) {
    }

    public record InterviewSlot(
            @JsonProperty("interview_id") String interviewId,
            @JsonProperty("application_id") String applicationId,
            String interviewer,
            @JsonProperty("scheduled_at") Instant scheduledAt,
            @JsonProperty("meeting_link") String meetingLink,
            String notes,
            String status,
            @JsonProperty("created_at") Instant createdAt
    ) {
    }

    public record StatusTokenIssued(
            String token,
            @JsonProperty("application_id") String applicationId,
            @JsonProperty("status_url") String statusUrl,
            @JsonProperty("issued_at") Instant issuedAt
    ) {
    }

    public record CandidateStatusSnapshot(
            @JsonProperty("application_id") String applicationId,
            @JsonProperty("job_id") long jobId,
            @JsonProperty("processing_status") String processingStatus,
            String decision,
            @JsonProperty("checked_at") Instant checkedAt
    ) {
    }
}
