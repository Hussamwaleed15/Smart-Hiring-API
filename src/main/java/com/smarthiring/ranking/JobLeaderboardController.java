package com.smarthiring.ranking;

import com.smarthiring.applications.ApiErrorResponse;
import com.smarthiring.applications.ApplicationErrorCode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class JobLeaderboardController {

    private final LeaderboardRepository leaderboardRepository;

    public JobLeaderboardController(LeaderboardRepository leaderboardRepository) {
        this.leaderboardRepository = Objects.requireNonNull(leaderboardRepository, "leaderboardRepository must not be null");
    }

    @GetMapping(path = "/api/v1/jobs/{job_id}/leaderboard", produces = "application/json")
    public ResponseEntity<LeaderboardResponse> getLeaderboard(
            @PathVariable("job_id") long jobId,
            @RequestParam(name = "limit", required = false, defaultValue = "20") int limit,
            @RequestParam(name = "offset", required = false, defaultValue = "0") int offset,
            @RequestParam(name = "min_score", required = false, defaultValue = "0") BigDecimal minScore,
            @RequestParam(name = "decision", required = false, defaultValue = "all") String decision,
            @RequestParam(name = "skill", required = false) List<String> skills,
            @RequestParam(name = "include_knocked_out", required = false, defaultValue = "false") boolean includeKnockedOut,
            @RequestParam(name = "include", required = false) String include
    ) {
        List<String> flattenedSkills = flattenSkills(skills);
        boolean includeBreakdown = include != null && include.trim().equalsIgnoreCase("breakdown");

        LeaderboardQuery query = LeaderboardQuery.builder(jobId)
                .limit(limit)
                .offset(offset)
                .minScore(minScore)
                .decisionParam(decision)
                .skills(flattenedSkills)
                .includeKnockedOut(includeKnockedOut)
                .includeBreakdown(includeBreakdown)
                .build();

        return ResponseEntity.ok(leaderboardRepository.queryLeaderboard(query));
    }

    private static List<String> flattenSkills(List<String> rawSkills) {
        if (rawSkills == null || rawSkills.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String item : rawSkills) {
            if (item == null || item.isBlank()) {
                continue;
            }
            for (String token : item.split(",")) {
                String trimmed = token.trim();
                if (!trimmed.isEmpty()) {
                    out.add(trimmed);
                }
            }
        }
        return out;
    }

    @ExceptionHandler(JobNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleJobNotFound(JobNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiErrorResponse.of(ApplicationErrorCode.JOB_NOT_FOUND, exception.getMessage()));
    }

    @ExceptionHandler({InvalidLeaderboardQueryException.class, IllegalArgumentException.class})
    public ResponseEntity<ApiErrorResponse> handleInvalidQuery(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiErrorResponse.of(ApplicationErrorCode.VALIDATION_ERROR, exception.getMessage()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiErrorResponse.of(ApplicationErrorCode.VALIDATION_ERROR, "invalid query or path parameter"));
    }
}
