package com.smarthiring.bonus;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.smarthiring.applications.ApiErrorResponse;
import com.smarthiring.applications.ApplicationErrorCode;
import com.smarthiring.applications.ApplicationQueryRepository;
import com.smarthiring.applications.ApplicationViewResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/v1/bonus")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class BonusFeaturesController {

    private final BonusFeaturesService service;
    private final ObjectProvider<ApplicationQueryRepository> applicationQueryRepositoryProvider;

    public BonusFeaturesController(
            BonusFeaturesService service,
            ObjectProvider<ApplicationQueryRepository> applicationQueryRepositoryProvider
    ) {
        this.service = service;
        this.applicationQueryRepositoryProvider = applicationQueryRepositoryProvider;
    }

    @PostMapping(path = "/jobs/{job_id}/webhooks", produces = "application/json")
    public ResponseEntity<BonusFeaturesService.WebhookSubscription> registerWebhook(
            @PathVariable("job_id") long jobId,
            @RequestBody RegisterWebhookRequest request
    ) {
        BonusFeaturesService.WebhookSubscription created = service.registerWebhook(
                jobId,
                request == null ? null : request.url(),
                request == null ? null : request.events()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping(path = "/jobs/{job_id}/webhooks", produces = "application/json")
    public ResponseEntity<Map<String, Object>> listWebhooks(@PathVariable("job_id") long jobId) {
        return ResponseEntity.ok(Map.of(
                "job_id", jobId,
                "webhooks", service.listWebhooks(jobId)
        ));
    }

    @DeleteMapping(path = "/jobs/{job_id}/webhooks/{webhook_id}", produces = "application/json")
    public ResponseEntity<Map<String, Object>> deleteWebhook(
            @PathVariable("job_id") long jobId,
            @PathVariable("webhook_id") String webhookId
    ) {
        boolean removed = service.deleteWebhook(jobId, webhookId);
        if (!removed) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("status", "error", "code", "WEBHOOK_NOT_FOUND", "message", "webhook not found"));
        }
        return ResponseEntity.ok(Map.of("status", "deleted", "webhook_id", webhookId));
    }

    @PostMapping(path = "/applications/{application_id}/interviews", produces = "application/json")
    public ResponseEntity<BonusFeaturesService.InterviewSlot> scheduleInterview(
            @PathVariable("application_id") String applicationId,
            @RequestBody ScheduleInterviewRequest request
    ) {
        BonusFeaturesService.InterviewSlot slot = service.scheduleInterview(
                applicationId,
                request == null ? null : request.interviewer(),
                request == null ? null : request.scheduledAt(),
                request == null ? null : request.meetingLink(),
                request == null ? null : request.notes()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(slot);
    }

    @GetMapping(path = "/applications/{application_id}/interviews", produces = "application/json")
    public ResponseEntity<Map<String, Object>> listInterviews(@PathVariable("application_id") String applicationId) {
        return ResponseEntity.ok(Map.of(
                "application_id", applicationId,
                "interviews", service.listInterviews(applicationId)
        ));
    }

    @PatchMapping(path = "/interviews/{interview_id}", produces = "application/json")
    public ResponseEntity<Object> updateInterviewStatus(
            @PathVariable("interview_id") String interviewId,
            @RequestBody UpdateInterviewRequest request
    ) {
        Optional<BonusFeaturesService.InterviewSlot> updated = service.updateInterview(
                interviewId,
                request == null ? null : request.status(),
                request == null ? null : request.scheduledAt()
        );
        if (updated.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("status", "error", "code", "INTERVIEW_NOT_FOUND", "message", "interview not found"));
        }
        return ResponseEntity.ok(updated.get());
    }

    @PostMapping(path = "/applications/{application_id}/status-token", produces = "application/json")
    public ResponseEntity<BonusFeaturesService.StatusTokenIssued> issueStatusToken(
            @PathVariable("application_id") String applicationId
    ) {
        long jobId = 0L;
        String processingStatus = "QUEUED";
        String decision = "NEW";
        ApplicationQueryRepository repo = applicationQueryRepositoryProvider == null
                ? null
                : applicationQueryRepositoryProvider.getIfAvailable();
        if (repo != null) {
            Optional<ApplicationViewResponse> app = repo.findByApplicationId(applicationId);
            if (app.isPresent()) {
                jobId = app.get().jobId();
                processingStatus = app.get().processingStatus().name();
                decision = app.get().decision().name();
            }
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.issueCandidateStatusToken(applicationId, jobId, processingStatus, decision));
    }

    @GetMapping(path = "/candidate-status/{token}", produces = "application/json")
    public ResponseEntity<Object> lookupCandidateStatus(@PathVariable("token") String token) {
        Optional<BonusFeaturesService.CandidateStatusSnapshot> snapshot = service.lookupCandidateStatus(token);
        if (snapshot.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("status", "error", "code", "TOKEN_NOT_FOUND", "message", "invalid status token"));
        }
        BonusFeaturesService.CandidateStatusSnapshot current = snapshot.get();
        ApplicationQueryRepository repo = applicationQueryRepositoryProvider == null
                ? null
                : applicationQueryRepositoryProvider.getIfAvailable();
        if (repo != null) {
            Optional<ApplicationViewResponse> live = repo.findByApplicationId(current.applicationId());
            if (live.isPresent()) {
                current = new BonusFeaturesService.CandidateStatusSnapshot(
                        live.get().applicationId(),
                        live.get().jobId(),
                        live.get().processingStatus().name(),
                        live.get().decision().name(),
                        Instant.now()
                );
            }
        }
        return ResponseEntity.ok(current);
    }

    @GetMapping(path = "/jobs/{job_id}/interviews", produces = "application/json")
    public ResponseEntity<Map<String, Object>> listJobInterviews(@PathVariable("job_id") long jobId) {
        return ResponseEntity.ok(Map.of("job_id", jobId, "interviews", service.listJobInterviews(jobId)));
    }

    @GetMapping(path = "/jobs/{job_id}/webhooks/{webhook_id}/deliveries", produces = "application/json")
    public ResponseEntity<Map<String, Object>> listDeliveries(
            @PathVariable("job_id") long jobId,
            @PathVariable("webhook_id") String webhookId
    ) {
        return ResponseEntity.ok(Map.of("webhook_id", webhookId, "deliveries", service.listDeliveries(jobId, webhookId)));
    }

    /** Candidate-facing tracking page data (public: the token is the credential; no score, rank or notes). */
    @GetMapping(path = "/track/{token}", produces = "application/json")
    public ResponseEntity<Object> track(@PathVariable("token") String token) {
        Optional<BonusFeaturesService.CandidateTrackingView> view = service.trackingView(token);
        if (view.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("status", "error", "code", "TOKEN_NOT_FOUND", "message", "invalid or expired link"));
        }
        return ResponseEntity.ok(view.get());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleBadRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiErrorResponse.of(ApplicationErrorCode.VALIDATION_ERROR, exception.getMessage()));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RegisterWebhookRequest(
            String url,
            List<String> events
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ScheduleInterviewRequest(
            String interviewer,
            @JsonProperty("scheduled_at") Instant scheduledAt,
            @JsonProperty("meeting_link") String meetingLink,
            String notes
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record UpdateInterviewRequest(
            String status,
            @JsonProperty("scheduled_at") Instant scheduledAt
    ) {
    }
}
