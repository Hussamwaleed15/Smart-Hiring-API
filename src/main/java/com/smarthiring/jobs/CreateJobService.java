package com.smarthiring.jobs;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;

@Service
class CreateJobService {
    private final CreateJobRepository repository;
    private final TransactionTemplate transaction;

    CreateJobService(CreateJobRepository repository, TransactionTemplate transaction) {
        this.repository = repository;
        this.transaction = transaction;
    }

    void create(CreateJobRequest request) {
        try {
            boolean inserted = Boolean.TRUE.equals(transaction.execute(status -> repository.insert(request)));
            if (!inserted) {
                throw new JobRequestException(HttpStatus.CONFLICT, "JOB_ALREADY_EXISTS", "job already exists");
            }
        } catch (DataAccessException | TransactionException exception) {
            if (connectionUnavailable(exception)) {
                throw new JobRequestException(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "database unavailable");
            }
            throw new JobRequestException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "could not create job");
        }
    }

    private static boolean connectionUnavailable(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && (sql.getSQLState().startsWith("08") || sql.getSQLState().equals("57P01"))) return true;
            if (cause instanceof CannotGetJdbcConnectionException && cause.getCause() == null) return true;
        }
        return false;
    }
}
