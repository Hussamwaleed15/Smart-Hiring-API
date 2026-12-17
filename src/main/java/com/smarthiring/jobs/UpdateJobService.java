package com.smarthiring.jobs;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.Objects;

@Service
class UpdateJobService {
    private final UpdateJobRepository repository;
    private final TransactionTemplate transaction;
    private final RescoreEventPublisher rescoreEventPublisher;

    UpdateJobService(
            UpdateJobRepository repository,
            TransactionTemplate transaction,
            RescoreEventPublisher rescoreEventPublisher
    ) {
        this.repository = repository;
        this.transaction = transaction;
        this.rescoreEventPublisher = rescoreEventPublisher;
    }

    private volatile com.smarthiring.ranking.JobChangeEmitter changeEmitter;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setChangeEmitter(com.smarthiring.ranking.JobChangeEmitter changeEmitter) {
        this.changeEmitter = changeEmitter;
    }

    UpdateJobResponse update(long jobId, UpdateJobRequest patch) {
        UpdateJobResponse result;
        try {
            result = transaction.execute(status -> applyUpdate(jobId, patch));
        } catch (JobRequestException ex) {
            throw ex;
        } catch (DataAccessException | TransactionException ex) {
            throw translateDatabaseError(ex);
        }
        if (result == null) {
            throw new JobRequestException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "could not update job");
        }
        var emitter = changeEmitter;
        if (emitter != null && result.rescoring()) {
            emitter.emit(jobId, "JOB_UPDATED", java.util.Map.of("version", result.version()));
        }
        if (result.rescoring()) {
            rescoreEventPublisher.publish(jobId, result.version());
        }
        return result;
    }

    private UpdateJobResponse applyUpdate(long jobId, UpdateJobRequest patch) {
        UpdateJobRepository.StoredJob existing = repository.findForUpdate(jobId)
                .orElseThrow(() -> new JobRequestException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "job not found"));

        var mergedRequirements = new CreateJobRequest.Requirements(
                patch.hasRequiredSkills() ? patch.requiredSkills() : existing.requirements().requiredSkills(),
                patch.hasNiceToHaveSkills() ? patch.niceToHaveSkills() : existing.requirements().niceToHaveSkills(),
                patch.hasMinYearsExperience() ? patch.minYearsExperience() : existing.requirements().minYearsExperience(),
                patch.hasMinEducation() ? patch.minEducation() : existing.requirements().minEducation()
        );
        var mergedWeights = patch.hasWeights() ? patch.weights() : existing.weights();
        String mergedDescription = patch.hasDescription() ? patch.description() : existing.description();

        boolean scoringChanged = !Objects.equals(existing.description(), mergedDescription)
                || !Objects.equals(existing.requirements(), mergedRequirements)
                || !weightsEqual(existing.weights(), mergedWeights);

        int nextVersion = scoringChanged ? existing.version() + 1 : existing.version();

        var updated = new UpdateJobRepository.StoredJob(
                existing.jobId(),
                patch.hasTitle() ? patch.title() : existing.title(),
                mergedDescription,
                patch.hasLocation() ? patch.location() : existing.location(),
                patch.hasRemote() ? patch.remote() : existing.remote(),
                mergedRequirements,
                mergedWeights,
                patch.hasTopN() ? patch.topN() : existing.topN(),
                patch.hasBlindReview() ? patch.blindReview() : existing.blindReview(),
                patch.hasClosesAt() ? patch.closesAt() : existing.closesAt(),
                nextVersion
        );
        repository.update(updated);
        return new UpdateJobResponse("updated", jobId, nextVersion, scoringChanged);
    }

    private static boolean weightsEqual(CreateJobRequest.Weights a, CreateJobRequest.Weights b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.skills().compareTo(b.skills()) == 0
                && a.experience().compareTo(b.experience()) == 0
                && a.education().compareTo(b.education()) == 0
                && a.textSimilarity().compareTo(b.textSimilarity()) == 0;
    }

    private static JobRequestException translateDatabaseError(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && (sql.getSQLState().startsWith("08") || sql.getSQLState().equals("57P01"))) {
                return new JobRequestException(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "database unavailable");
            }
            if (cause instanceof CannotGetJdbcConnectionException && cause.getCause() == null) {
                return new JobRequestException(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "database unavailable");
            }
        }
        return new JobRequestException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "could not update job");
    }
}
