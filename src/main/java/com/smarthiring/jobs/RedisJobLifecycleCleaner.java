package com.smarthiring.jobs;

import com.smarthiring.redis.RedisKeySchema;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
class RedisJobLifecycleCleaner implements JobLifecycleRedisCleaner {
    private static final int DELETE_BATCH_SIZE = 500;

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectProvider<RedisKeySchema> keySchemaProvider;

    RedisJobLifecycleCleaner(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<RedisKeySchema> keySchemaProvider
    ) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.keySchemaProvider = keySchemaProvider;
    }

    @Override
    public void markClosed(long jobId) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        RedisKeySchema schema = keySchemaProvider.getIfAvailable();
        if (redis == null || schema == null || jobId <= 0) {
            return;
        }
        try {
            redis.opsForSet().remove(schema.jobsOpen(), Long.toString(jobId));
            if (Boolean.TRUE.equals(redis.hasKey(schema.job(jobId)))) {
                redis.opsForHash().put(schema.job(jobId), "status", "CLOSED");
            }
            for (String key : jobKeys(schema, jobId)) {
                redis.expire(key, RedisKeySchema.CLOSED_JOB_TTL);
            }
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    public void deleteJobData(long jobId, List<String> applicationIds) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        RedisKeySchema schema = keySchemaProvider.getIfAvailable();
        if (redis == null || schema == null || jobId <= 0) {
            return;
        }
        try {
            String jobIdStr = Long.toString(jobId);
            redis.opsForSet().remove(schema.jobsIds(), jobIdStr);
            redis.opsForSet().remove(schema.jobsOpen(), jobIdStr);
            redis.delete(jobKeys(schema, jobId));

            if (applicationIds != null && !applicationIds.isEmpty()) {
                for (int i = 0; i < applicationIds.size(); i += DELETE_BATCH_SIZE) {
                    int end = Math.min(i + DELETE_BATCH_SIZE, applicationIds.size());
                    List<String> appKeys = new ArrayList<>(end - i);
                    for (int j = i; j < end; j++) {
                        appKeys.add(schema.application(applicationIds.get(j)));
                    }
                    redis.delete(appKeys);
                }
            }
        } catch (RuntimeException ignored) {
        }
    }

    private static List<String> jobKeys(RedisKeySchema schema, long jobId) {
        String jobKey = schema.job(jobId);
        return List.of(
                jobKey,
                schema.jobRank(jobId),
                jobKey + ":rank:exact",
                jobKey + ":knocked_out",
                jobKey + ":ko:exact",
                schema.jobEmails(jobId),
                schema.jobChanges(jobId),
                schema.jobHistogram(jobId),
                schema.jobSkills(jobId),
                schema.jobTop(jobId)
        );
    }
}
