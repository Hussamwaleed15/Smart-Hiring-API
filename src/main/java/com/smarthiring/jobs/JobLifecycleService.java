package com.smarthiring.jobs;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.Optional;

@Service
class JobLifecycleService {
    private final JobLifecycleRepository repository;
    private final TransactionTemplate transaction;
    private final JobLifecycleRedisCleaner redisCleaner;

    JobLifecycleService(
            JobLifecycleRepository repository,
            TransactionTemplate transaction,
            JobLifecycleRedisCleaner redisCleaner
    ) {
        this.repository = repository;
        this.transaction = transaction;
        this.redisCleaner = redisCleaner;
    }

    private volatile com.smarthiring.ranking.JobChangeEmitter changeEmitter;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setChangeEmitter(com.smarthiring.ranking.JobChangeEmitter changeEmitter) {
        this.changeEmitter = changeEmitter;
    }

    CloseJobResponse close(long jobId) {
        boolean closed;
        try {
            closed = Boolean.TRUE.equals(transaction.execute(status -> repository.closeJob(jobId)));
        } catch (DataAccessException | TransactionException ex) {
            throw translateDatabaseError(ex, "could not close job");
        }
        if (!closed) {
            throw new JobRequestException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "job not found");
        }
        redisCleaner.markClosed(jobId);
        var emitter = changeEmitter;
        if (emitter != null) {
            emitter.emit(jobId, "JOB_CLOSED", java.util.Map.of());
        }
        return new CloseJobResponse("closed", jobId);
    }

    DeleteJobResponse delete(long jobId) {
        Optional<JobLifecycleRepository.DeletedJobRecord> deleted;
        try {
            deleted = transaction.execute(status -> repository.deleteJob(jobId));
        } catch (DataAccessException | TransactionException ex) {
            throw translateDatabaseError(ex, "could not delete job");
        }
        if (deleted == null || deleted.isEmpty()) {
            throw new JobRequestException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "job not found");
        }
        JobLifecycleRepository.DeletedJobRecord record = deleted.get();
        redisCleaner.deleteJobData(record.jobId(), record.applicationIds());
        return new DeleteJobResponse("deleted", record.jobId(), record.applicationIds().size());
    }

    private static JobRequestException translateDatabaseError(Throwable exception, String fallbackMessage) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && (sql.getSQLState().startsWith("08") || sql.getSQLState().equals("57P01"))) {
                return new JobRequestException(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "database unavailable");
            }
            if (cause instanceof CannotGetJdbcConnectionException && cause.getCause() == null) {
                return new JobRequestException(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "database unavailable");
            }
        }
        return new JobRequestException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", fallbackMessage);
    }
}
