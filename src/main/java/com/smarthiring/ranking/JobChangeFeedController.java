package com.smarthiring.ranking;

import com.smarthiring.applications.ApiErrorResponse;
import com.smarthiring.applications.ApplicationContractException;
import com.smarthiring.applications.ApplicationErrorCode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class JobChangeFeedController {

    private static final int MAX_CHANGES_LIMIT = 1000;

    private final ChangeFeedRepository changeFeedRepository;
    private final JobSseStreamHub streamHub;

    public JobChangeFeedController(ChangeFeedRepository changeFeedRepository, JobSseStreamHub streamHub) {
        this.changeFeedRepository = Objects.requireNonNull(changeFeedRepository, "changeFeedRepository must not be null");
        this.streamHub = Objects.requireNonNull(streamHub, "streamHub must not be null");
    }

    @GetMapping(path = "/api/v1/jobs/{job_id}/changes", produces = "application/json")
    public ResponseEntity<ChangeFeedResponse> getChanges(
            @PathVariable("job_id") long jobId,
            @RequestParam(name = "after_seq", required = false, defaultValue = "0") long afterSeq,
            @RequestParam(name = "limit", required = false, defaultValue = "100") int limit,
            @RequestParam(name = "types", required = false) String types
    ) {
        if (afterSeq < 0L) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.VALIDATION_ERROR,
                    "after_seq must be >= 0"
            );
        }
        if (limit < 1 || limit > MAX_CHANGES_LIMIT) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.VALIDATION_ERROR,
                    "limit must be between 1 and " + MAX_CHANGES_LIMIT
            );
        }
        if (!changeFeedRepository.jobExists(jobId)) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.JOB_NOT_FOUND,
                    "job not found: " + jobId
            );
        }
        Set<String> typeFilter = parseTypes(types);
        return ResponseEntity.ok(changeFeedRepository.fetchChanges(jobId, afterSeq, limit, typeFilter));
    }

    @GetMapping(path = "/api/v1/jobs/{job_id}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamChanges(
            @PathVariable("job_id") long jobId,
            @RequestHeader(name = "Last-Event-ID", required = false) String lastEventId,
            @RequestParam(name = "after_seq", required = false) Long afterSeq,
            @RequestParam(name = "types", required = false) String types
    ) {
        if (!changeFeedRepository.jobExists(jobId)) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.JOB_NOT_FOUND,
                    "job not found: " + jobId
            );
        }
        long resolvedCursor = resolveCursor(lastEventId, afterSeq);
        Set<String> typeFilter = parseTypes(types);
        return streamHub.subscribe(jobId, resolvedCursor, typeFilter);
    }

    private static long resolveCursor(String lastEventId, Long afterSeq) {
        if (lastEventId != null && !lastEventId.isBlank()) {
            try {
                long parsed = Long.parseLong(lastEventId.trim());
                if (parsed >= 0L) {
                    return parsed;
                }
            } catch (NumberFormatException e) {
                throw new ApplicationContractException(
                        ApplicationErrorCode.VALIDATION_ERROR,
                        "Last-Event-ID must be a non-negative integer"
                );
            }
        }
        if (afterSeq != null) {
            if (afterSeq < 0L) {
                throw new ApplicationContractException(
                        ApplicationErrorCode.VALIDATION_ERROR,
                        "after_seq must be >= 0"
                );
            }
            return afterSeq;
        }
        return 0L;
    }

    private static Set<String> parseTypes(String types) {
        if (types == null || types.isBlank()) {
            return Set.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String token : types.split(",")) {
            String trimmed = token.trim().toUpperCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return Set.copyOf(result);
    }

    @ExceptionHandler(ApplicationContractException.class)
    public ResponseEntity<ApiErrorResponse> handleContractException(ApplicationContractException exception) {
        return ResponseEntity.status(exception.httpStatus()).body(exception.response());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiErrorResponse.of(ApplicationErrorCode.VALIDATION_ERROR, "invalid query or path parameter"));
    }
}
