package com.smarthiring.jobs;

import com.smarthiring.redis.RedisKeySchema;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.stereotype.Service;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

@Service
class JobQueryService {
    private final JobQueryRepository repository;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectProvider<RedisKeySchema> keySchemaProvider;

    JobQueryService(
            JobQueryRepository repository,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<RedisKeySchema> keySchemaProvider
    ) {
        this.repository = repository;
        this.redisTemplateProvider = redisTemplateProvider;
        this.keySchemaProvider = keySchemaProvider;
    }

    JobListResponse list(String statusParam, int limit, int offset) {
        String normalizedStatus = normalizeStatus(statusParam);
        validatePagination(limit, offset);
        try {
            long total = repository.countByStatus(normalizedStatus);
            List<JobViewResponse> jobs = repository.listByStatus(normalizedStatus, limit, offset)
                    .stream()
                    .map(this::mergeLiveRedisCounters)
                    .toList();
            return new JobListResponse(total, limit, offset, jobs);
        } catch (DataAccessException ex) {
            throw translateDatabaseError(ex);
        }
    }

    JobViewResponse getById(long jobId) {
        try {
            JobViewResponse job = repository.findById(jobId)
                    .orElseThrow(() -> new JobRequestException(
                            HttpStatus.NOT_FOUND,
                            "JOB_NOT_FOUND",
                            "job not found"
                    ));
            return mergeLiveRedisCounters(job);
        } catch (DataAccessException ex) {
            throw translateDatabaseError(ex);
        }
    }

    private JobViewResponse mergeLiveRedisCounters(JobViewResponse job) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        RedisKeySchema schema = keySchemaProvider.getIfAvailable();
        if (redis == null || schema == null) {
            return job;
        }
        try {
            Map<Object, Object> hash = redis.opsForHash().entries(schema.job(job.jobId()));
            if (hash == null || hash.isEmpty()) {
                return job;
            }
            long received = Math.max(job.counters().received(), parseLong(hash.get("received")));
            long scored = Math.max(job.counters().scored(), parseLong(hash.get("scored")));
            long knockedOut = Math.max(job.counters().knockedOut(), parseLong(hash.get("knocked_out")));
            long shortlisted = Math.max(job.counters().shortlisted(), parseLong(hash.get("shortlisted")));
            long changeSeq = Math.max(job.changeSeq(), parseLong(hash.get("change_seq")));

            return new JobViewResponse(
                    job.jobId(),
                    job.title(),
                    job.description(),
                    job.location(),
                    job.remote(),
                    job.requiredSkills(),
                    job.niceToHaveSkills(),
                    job.minYearsExperience(),
                    job.minEducation(),
                    job.weights(),
                    job.topN(),
                    job.blindReview(),
                    job.closesAt(),
                    job.status(),
                    job.version(),
                    new JobViewResponse.Counters(received, scored, knockedOut, shortlisted),
                    changeSeq,
                    job.createdAt(),
                    job.updatedAt()
            );
        } catch (RuntimeException ignored) {
            return job;
        }
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return "ALL";
        }
        String upper = status.trim().toUpperCase();
        if (!"ALL".equals(upper) && !"OPEN".equals(upper) && !"CLOSED".equals(upper)) {
            throw JobRequestException.validation("status");
        }
        return upper;
    }

    private static void validatePagination(int limit, int offset) {
        if (limit < 1 || limit > 500) {
            throw JobRequestException.validation("limit");
        }
        if (offset < 0) {
            throw JobRequestException.validation("offset");
        }
    }

    private static long parseLong(Object value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static JobRequestException translateDatabaseError(DataAccessException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && (sql.getSQLState().startsWith("08") || sql.getSQLState().equals("57P01"))) {
                return new JobRequestException(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "database unavailable");
            }
            if (cause instanceof CannotGetJdbcConnectionException && cause.getCause() == null) {
                return new JobRequestException(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "database unavailable");
            }
        }
        return new JobRequestException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "could not read jobs");
    }
}
