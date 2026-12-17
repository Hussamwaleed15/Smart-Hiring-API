package com.smarthiring.bonus;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Array;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Webhooks, interviews and candidate status tokens.
 *
 * <p>With a {@link JdbcTemplate} (production) everything is stored in PostgreSQL (Flyway V3) and survives restarts;
 * status tokens are stored only as SHA-256 hashes. Without one (unit tests) the original in-memory behaviour is kept.
 */
public class BonusFeaturesService {

    public static final Set<String> ALLOWED_WEBHOOK_EVENTS = Set.of(
            "APPLICATION_SCORED", "TOP_CHANGED", "DECISION_CHANGED", "JOB_UPDATED", "RESCORE_COMPLETED", "JOB_CLOSED"
    );
    private static final Set<String> ALLOWED_INTERVIEW_STATUSES = Set.of("SCHEDULED", "COMPLETED", "CANCELLED");
    private static final Duration STATUS_TOKEN_TTL = Duration.ofDays(30);

    private final SecureRandom secureRandom = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final Set<String> allowedPrivateHosts;
    private final boolean resolveHosts;

    // in-memory mode only
    private final Map<Long, CopyOnWriteArrayList<WebhookSubscription>> webhooksByJob = new ConcurrentHashMap<>();
    private final Map<String, CopyOnWriteArrayList<InterviewSlot>> interviewsByApp = new ConcurrentHashMap<>();
    private final Map<String, InterviewSlot> interviewsById = new ConcurrentHashMap<>();
    private final Map<String, CandidateStatusSnapshot> statusByToken = new ConcurrentHashMap<>();

    public BonusFeaturesService() {
        this(null, Set.of(), false);
    }

    public BonusFeaturesService(JdbcTemplate jdbc, Set<String> allowedPrivateHosts, boolean resolveHosts) {
        this.jdbc = jdbc;
        this.allowedPrivateHosts = allowedPrivateHosts == null ? Set.of() : Set.copyOf(allowedPrivateHosts);
        this.resolveHosts = resolveHosts;
    }

    public boolean persistent() {
        return jdbc != null;
    }

    // ------------------------------------------------------------------ webhooks

    public WebhookSubscription registerWebhook(long jobId, String url, List<String> events) {
        if (jobId <= 0L) {
            throw new IllegalArgumentException("job_id must be positive");
        }
        validateWebhookUrl(url);
        List<String> normalizedEvents = normalizeEvents(events);
        String id = "wh-" + UUID.randomUUID().toString().substring(0, 8);
        String secret = randomToken(24);
        Instant now = Instant.now();
        if (jdbc != null) {
            Integer jobs = jdbc.queryForObject("SELECT count(*) FROM jobs WHERE job_id = ?", Integer.class, jobId);
            if (jobs == null || jobs == 0) {
                throw new IllegalArgumentException("job not found: " + jobId);
            }
            jdbc.update(con -> {
                var ps = con.prepareStatement(
                        "INSERT INTO webhooks (webhook_id, job_id, url, events, secret, created_at) VALUES (?,?,?,?,?,?)");
                ps.setString(1, id);
                ps.setLong(2, jobId);
                ps.setString(3, url.trim());
                ps.setArray(4, con.createArrayOf("text", normalizedEvents.toArray()));
                ps.setString(5, secret);
                ps.setTimestamp(6, Timestamp.from(now));
                return ps;
            });
            // The signing secret is returned once, at registration.
            return new WebhookSubscription(id, jobId, url.trim(), normalizedEvents, now, secret);
        }
        WebhookSubscription sub = new WebhookSubscription(id, jobId, url.trim(), normalizedEvents, now, secret);
        webhooksByJob.computeIfAbsent(jobId, ignored -> new CopyOnWriteArrayList<>()).add(sub.withoutSecret());
        return sub;
    }

    public List<WebhookSubscription> listWebhooks(long jobId) {
        if (jdbc != null) {
            return jdbc.query("SELECT webhook_id, job_id, url, events, created_at FROM webhooks WHERE job_id = ? "
                            + "ORDER BY created_at",
                    (rs, i) -> new WebhookSubscription(rs.getString(1), rs.getLong(2), rs.getString(3),
                            textArray(rs.getArray(4)), rs.getTimestamp(5).toInstant(), null), jobId);
        }
        CopyOnWriteArrayList<WebhookSubscription> list = webhooksByJob.get(jobId);
        return list == null ? List.of() : List.copyOf(list);
    }

    public boolean deleteWebhook(long jobId, String webhookId) {
        if (jdbc != null) {
            return jdbc.update("DELETE FROM webhooks WHERE job_id = ? AND webhook_id = ?", jobId, webhookId) > 0;
        }
        CopyOnWriteArrayList<WebhookSubscription> list = webhooksByJob.get(jobId);
        return list != null && list.removeIf(item -> item.webhookId().equals(webhookId));
    }

    /** Subscriptions (with secrets) interested in an event; used by the dispatcher only. */
    public List<WebhookTarget> targetsFor(long jobId, String eventType) {
        if (jdbc == null) {
            return List.of();
        }
        return jdbc.query("SELECT webhook_id, url, secret FROM webhooks WHERE job_id = ? AND ? = ANY(events)",
                (rs, i) -> new WebhookTarget(rs.getString(1), rs.getString(2), rs.getString(3)), jobId, eventType);
    }

    public void recordDelivery(String webhookId, String eventType, Long seq, int attempts, Integer statusCode,
                               boolean succeeded, String error) {
        if (jdbc == null) {
            return;
        }
        jdbc.update("INSERT INTO webhook_deliveries (webhook_id, event_type, event_seq, attempts, status_code, "
                        + "succeeded, error) SELECT CAST(? AS VARCHAR), CAST(? AS VARCHAR), CAST(? AS BIGINT), CAST(? AS SMALLINT), "
                        + "CAST(? AS INTEGER), CAST(? AS BOOLEAN), CAST(? AS VARCHAR) WHERE EXISTS (SELECT 1 FROM webhooks WHERE webhook_id = ?)",
                webhookId, eventType, seq, attempts, statusCode, succeeded,
                error == null ? null : error.substring(0, Math.min(300, error.length())), webhookId);
    }

    public List<Map<String, Object>> listDeliveries(long jobId, String webhookId) {
        if (jdbc == null) {
            return List.of();
        }
        return jdbc.queryForList("SELECT d.delivery_id, d.event_type, d.event_seq, d.attempts, d.status_code, "
                + "d.succeeded, d.error, d.delivered_at FROM webhook_deliveries d JOIN webhooks w USING (webhook_id) "
                + "WHERE w.job_id = ? AND d.webhook_id = ? ORDER BY d.delivered_at DESC LIMIT 50", jobId, webhookId);
    }

    // ------------------------------------------------------------------ interviews

    public InterviewSlot scheduleInterview(String applicationId, String interviewer, Instant scheduledAt,
                                           String meetingLink, String notes) {
        if (applicationId == null || applicationId.isBlank()) {
            throw new IllegalArgumentException("application_id must not be blank");
        }
        if (interviewer == null || interviewer.isBlank() || interviewer.length() > 120) {
            throw new IllegalArgumentException("interviewer must be 1-120 characters");
        }
        if (scheduledAt == null) {
            throw new IllegalArgumentException("scheduled_at must not be null");
        }
        validateMeetingLink(meetingLink);
        InterviewSlot slot = new InterviewSlot("int-" + UUID.randomUUID().toString().substring(0, 8),
                applicationId.trim(), interviewer.trim(), scheduledAt, meetingLink == null ? "" : meetingLink.trim(),
                notes == null ? "" : notes.trim(), "SCHEDULED", Instant.now());
        if (jdbc != null) {
            Integer apps = jdbc.queryForObject("SELECT count(*) FROM applications WHERE application_id = ?",
                    Integer.class, slot.applicationId());
            if (apps == null || apps == 0) {
                throw new IllegalArgumentException("application not found: " + slot.applicationId());
            }
            jdbc.update("INSERT INTO interviews (interview_id, application_id, interviewer, scheduled_at, meeting_link,"
                            + " notes, status, created_at) VALUES (?,?,?,?,?,?,?,?)",
                    slot.interviewId(), slot.applicationId(), slot.interviewer(), Timestamp.from(scheduledAt),
                    slot.meetingLink(), slot.notes(), slot.status(), Timestamp.from(slot.createdAt()));
            return slot;
        }
        interviewsByApp.computeIfAbsent(slot.applicationId(), ignored -> new CopyOnWriteArrayList<>()).add(slot);
        interviewsById.put(slot.interviewId(), slot);
        return slot;
    }

    public List<InterviewSlot> listInterviews(String applicationId) {
        if (jdbc != null) {
            return jdbc.query(INTERVIEW_SELECT + " WHERE application_id = ? ORDER BY scheduled_at", this::mapInterview,
                    applicationId);
        }
        CopyOnWriteArrayList<InterviewSlot> list = interviewsByApp.get(applicationId);
        return list == null ? List.of() : List.copyOf(list);
    }

    /** All interviews of a job (for the schedule view), with candidate name unless the job is blind-reviewed. */
    public List<Map<String, Object>> listJobInterviews(long jobId) {
        if (jdbc == null) {
            return List.of();
        }
        return jdbc.queryForList("SELECT i.interview_id, i.application_id, CASE WHEN j.blind_review THEN "
                + "'Candidate ' || a.application_id ELSE a.name END AS candidate, i.interviewer, i.scheduled_at, "
                + "i.meeting_link, i.status FROM interviews i JOIN applications a USING (application_id) "
                + "JOIN jobs j ON j.job_id = a.job_id WHERE a.job_id = ? ORDER BY i.scheduled_at", jobId);
    }

    /** Status change and/or reschedule. */
    public Optional<InterviewSlot> updateInterview(String interviewId, String status, Instant scheduledAt) {
        String normalized = null;
        if (status != null && !status.isBlank()) {
            normalized = status.trim().toUpperCase(Locale.ROOT);
            if (!ALLOWED_INTERVIEW_STATUSES.contains(normalized)) {
                throw new IllegalArgumentException("status must be SCHEDULED, COMPLETED, or CANCELLED");
            }
        }
        if (normalized == null && scheduledAt == null) {
            throw new IllegalArgumentException("status or scheduled_at is required");
        }
        if (jdbc != null) {
            int n = jdbc.update("UPDATE interviews SET status = COALESCE(CAST(? AS VARCHAR), status), scheduled_at = "
                            + "COALESCE(CAST(? AS TIMESTAMPTZ), scheduled_at), updated_at = CURRENT_TIMESTAMP WHERE interview_id = ?",
                    normalized, scheduledAt == null ? null : Timestamp.from(scheduledAt), interviewId);
            if (n == 0) {
                return Optional.empty();
            }
            return jdbc.query(INTERVIEW_SELECT + " WHERE interview_id = ?", this::mapInterview, interviewId)
                    .stream().findFirst();
        }
        InterviewSlot existing = interviewsById.get(interviewId);
        if (existing == null) {
            return Optional.empty();
        }
        InterviewSlot updated = new InterviewSlot(existing.interviewId(), existing.applicationId(),
                existing.interviewer(), scheduledAt == null ? existing.scheduledAt() : scheduledAt,
                existing.meetingLink(), existing.notes(), normalized == null ? existing.status() : normalized,
                existing.createdAt());
        interviewsById.put(interviewId, updated);
        CopyOnWriteArrayList<InterviewSlot> list = interviewsByApp.get(existing.applicationId());
        if (list != null) {
            list.removeIf(item -> item.interviewId().equals(interviewId));
            list.add(updated);
        }
        return Optional.of(updated);
    }

    public Optional<InterviewSlot> updateInterviewStatus(String interviewId, String status) {
        if (status == null || status.isBlank()) {
            throw new IllegalArgumentException("status must not be blank");
        }
        return updateInterview(interviewId, status, null);
    }

    private static final String INTERVIEW_SELECT = "SELECT interview_id, application_id, interviewer, scheduled_at,"
            + " meeting_link, notes, status, created_at FROM interviews";

    private InterviewSlot mapInterview(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new InterviewSlot(rs.getString(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant(),
                rs.getString(5), rs.getString(6), rs.getString(7), rs.getTimestamp(8).toInstant());
    }

    // ------------------------------------------------------------------ candidate status tokens

    public StatusTokenIssued issueCandidateStatusToken(String applicationId, long jobId, String processingStatus,
                                                       String decision) {
        if (applicationId == null || applicationId.isBlank()) {
            throw new IllegalArgumentException("application_id must not be blank");
        }
        String token = randomToken(24);
        Instant now = Instant.now();
        if (jdbc != null) {
            Integer apps = jdbc.queryForObject("SELECT count(*) FROM applications WHERE application_id = ?",
                    Integer.class, applicationId.trim());
            if (apps == null || apps == 0) {
                throw new IllegalArgumentException("application not found: " + applicationId.trim());
            }
            jdbc.update("INSERT INTO status_tokens (token_hash, application_id, issued_at, expires_at) VALUES (?,?,?,?)",
                    sha256(token), applicationId.trim(), Timestamp.from(now),
                    Timestamp.from(now.plus(STATUS_TOKEN_TTL)));
        } else {
            statusByToken.put(token, new CandidateStatusSnapshot(applicationId.trim(), jobId,
                    processingStatus == null ? "QUEUED" : processingStatus, decision == null ? "NEW" : decision,
                    now));
        }
        return new StatusTokenIssued(token, applicationId.trim(), "/api/v1/bonus/candidate-status/" + token, now);
    }

    /** Resolves a token to its application id (empty when unknown or expired). */
    public Optional<String> resolveStatusToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        if (jdbc != null) {
            return jdbc.queryForList("SELECT application_id FROM status_tokens WHERE token_hash = ? AND expires_at > "
                    + "CURRENT_TIMESTAMP", String.class, sha256(token.trim())).stream().findFirst();
        }
        return Optional.ofNullable(statusByToken.get(token.trim())).map(CandidateStatusSnapshot::applicationId);
    }

    public Optional<CandidateStatusSnapshot> lookupCandidateStatus(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        if (jdbc == null) {
            return Optional.ofNullable(statusByToken.get(token.trim()));
        }
        return resolveStatusToken(token).flatMap(appId -> jdbc.query(
                "SELECT application_id, job_id, processing_status, decision FROM applications WHERE application_id = ?",
                (rs, i) -> new CandidateStatusSnapshot(rs.getString(1), rs.getLong(2), rs.getString(3),
                        rs.getString(4), Instant.now()), appId).stream().findFirst());
    }

    /**
     * Candidate-facing view: own application only, no score/rank, no recruiter notes, no other candidates.
     */
    public Optional<CandidateTrackingView> trackingView(String token) {
        if (jdbc == null) {
            return Optional.empty();
        }
        return resolveStatusToken(token).flatMap(appId -> jdbc.query(
                "SELECT a.application_id, j.title, j.status AS job_status, a.processing_status, a.decision, "
                        + "a.applied_at, a.scored_at FROM applications a JOIN jobs j ON j.job_id = a.job_id "
                        + "WHERE a.application_id = ?",
                (rs, i) -> {
                    String processing = rs.getString("processing_status");
                    String decision = rs.getString("decision");
                    Timestamp applied = rs.getTimestamp("applied_at");
                    Timestamp scored = rs.getTimestamp("scored_at");
                    List<TimelineStep> steps = new ArrayList<>();
                    steps.add(new TimelineStep("RECEIVED", "Application received", true,
                            applied == null ? null : applied.toInstant()));
                    steps.add(new TimelineStep("REVIEWED", "Application reviewed", "SCORED".equals(processing),
                            scored == null ? null : scored.toInstant()));
                    boolean shortlisted = "SHORTLISTED".equals(decision) || "HIRED".equals(decision);
                    steps.add(new TimelineStep("SHORTLISTED", "Shortlisted", shortlisted, null));
                    steps.add(new TimelineStep("DECISION", "HIRED".equals(decision) ? "Offer"
                            : "REJECTED".equals(decision) ? "Not selected" : "Final decision",
                            "HIRED".equals(decision) || "REJECTED".equals(decision), null));
                    String stage = switch (decision) {
                        case "HIRED" -> "Offer";
                        case "REJECTED" -> "Not selected";
                        case "SHORTLISTED" -> "Shortlisted";
                        default -> "FAILED".equals(processing) ? "We could not read your CV file"
                                : "SCORED".equals(processing) ? "Under review" : "Received";
                    };
                    List<CandidateInterview> interviews = jdbc.query("SELECT scheduled_at, status, meeting_link FROM "
                                    + "interviews WHERE application_id = ? AND status <> 'CANCELLED' ORDER BY scheduled_at",
                            (r2, j) -> new CandidateInterview(r2.getTimestamp(1).toInstant(), r2.getString(2),
                                    r2.getString(3)), rs.getString("application_id"));
                    return new CandidateTrackingView(rs.getString("application_id"), rs.getString("title"),
                            rs.getString("job_status"), stage, steps, interviews, Instant.now());
                }, appId).stream().findFirst());
    }

    // ------------------------------------------------------------------ validation

    /**
     * Rejects non-HTTP(S) URLs, credentials in URLs and (when hosts are resolved) any address that is loopback,
     * private, link-local, multicast, wildcard or IPv6 unique-local — the usual SSRF targets — unless the host is in
     * the explicit allow-list (used for a local test receiver).
     */
    public void validateWebhookUrl(String url) {
        if (url == null || url.isBlank() || url.length() > 500) {
            throw new IllegalArgumentException("url must not be blank (max 500 characters)");
        }
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("url must be a valid HTTP/HTTPS URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || uri.getHost() == null) {
            throw new IllegalArgumentException("url must use http or https with a valid host");
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException("url must not contain credentials");
        }
        if (resolveHosts) {
            assertPublicHost(uri.getHost());
        }
    }

    public void assertPublicHost(String host) {
        if (allowedPrivateHosts.contains(host.toLowerCase(Locale.ROOT))) {
            return;
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("webhook host cannot be resolved: " + host);
        }
        for (InetAddress a : addresses) {
            byte[] b = a.getAddress();
            boolean uniqueLocalV6 = b.length == 16 && (b[0] & 0xfe) == 0xfc;
            boolean cgnat = b.length == 4 && (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64;
            if (a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isAnyLocalAddress()
                    || a.isMulticastAddress() || uniqueLocalV6 || cgnat) {
                throw new IllegalArgumentException("webhook host resolves to a non-public address: " + host);
            }
        }
    }

    private static void validateMeetingLink(String link) {
        if (link == null || link.isBlank()) {
            return;
        }
        String l = link.trim().toLowerCase(Locale.ROOT);
        if (!(l.startsWith("https://") || l.startsWith("http://")) || l.length() > 500) {
            throw new IllegalArgumentException("meeting_link must be an http(s) URL");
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

    private String randomToken(int bytes) {
        byte[] b = new byte[bytes];
        secureRandom.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> textArray(Array array) throws java.sql.SQLException {
        if (array == null) {
            return List.of();
        }
        Object[] values = (Object[]) array.getArray();
        List<String> out = new ArrayList<>(values.length);
        for (Object v : values) {
            out.add(String.valueOf(v));
        }
        return out;
    }

    // ------------------------------------------------------------------ DTOs

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record WebhookSubscription(
            @JsonProperty("webhook_id") String webhookId,
            @JsonProperty("job_id") long jobId,
            String url,
            List<String> events,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("signing_secret") String signingSecret
    ) {
        WebhookSubscription withoutSecret() {
            return new WebhookSubscription(webhookId, jobId, url, events, createdAt, null);
        }
    }

    public record WebhookTarget(String webhookId, String url, String secret) {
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

    public record TimelineStep(String key, String label, boolean done, Instant at) {
    }

    public record CandidateInterview(@JsonProperty("scheduled_at") Instant scheduledAt, String status,
                                     @JsonProperty("meeting_link") String meetingLink) {
    }

    public record CandidateTrackingView(
            @JsonProperty("application_id") String applicationId,
            @JsonProperty("job_title") String jobTitle,
            @JsonProperty("job_status") String jobStatus,
            String stage,
            List<TimelineStep> timeline,
            List<CandidateInterview> interviews,
            @JsonProperty("checked_at") Instant checkedAt
    ) {
    }
}
