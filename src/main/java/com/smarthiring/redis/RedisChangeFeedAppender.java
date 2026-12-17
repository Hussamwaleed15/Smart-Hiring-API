package com.smarthiring.redis;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Appends one change event to a job's feed with a freshly reserved sequence number in a single atomic Redis step.
 *
 * <p>Reserving the number (HINCRBY) and appending the event (RPUSH) used to be two separate calls. The scoring Lua
 * script could run in between, take the next number and append its event first, so the feed became {@code …, 51, 50}.
 * A live SSE client that had already received 51 then dropped 50 for ever (clients only accept increasing
 * sequence numbers). This script does reserve, append, trim and publish atomically, exactly like the scoring script.
 */
public class RedisChangeFeedAppender {

    public static final long MAX_CHANGES = 10_000L;
    static final String SEQ_PLACEHOLDER = "\"__SEQ__\"";

    // KEYS[1] job hash, KEYS[2] feed list; ARGV[1] event JSON containing "seq":"__SEQ__", ARGV[2] channel, ARGV[3] cap
    private static final String SCRIPT = String.join("\n",
            "local seq = redis.call('HINCRBY', KEYS[1], 'change_seq', 1)",
            "local i, j = string.find(ARGV[1], '\"__SEQ__\"', 1, true)",
            "if not i then return redis.error_reply('missing seq placeholder') end",
            "local json = string.sub(ARGV[1], 1, i - 1) .. tostring(seq) .. string.sub(ARGV[1], j + 1)",
            "redis.call('RPUSH', KEYS[2], json)",
            "redis.call('LTRIM', KEYS[2], -tonumber(ARGV[3]), -1)",
            "redis.call('PUBLISH', ARGV[2], json)",
            "return seq");

    private static final DefaultRedisScript<Long> APPEND = new DefaultRedisScript<>(SCRIPT, Long.class);

    private final StringRedisTemplate redis;
    private final RedisKeySchema keys;
    private final ObjectMapper mapper;

    public RedisChangeFeedAppender(StringRedisTemplate redis, RedisKeySchema keys, ObjectMapper mapper) {
        this.redis = Objects.requireNonNull(redis, "redis must not be null");
        this.keys = Objects.requireNonNull(keys, "keys must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    /**
     * @param fields event fields other than {@code seq} and {@code type}, in output order
     * @return the sequence number given to the event
     * @throws org.springframework.dao.DataAccessException if Redis is unavailable (nothing was appended)
     */
    public long append(long jobId, String type, String ts, Map<String, Object> fields) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("seq", "__SEQ__");
        event.put("type", type);
        event.put("ts", ts);
        if (fields != null) {
            fields.forEach((k, v) -> {
                if (!"seq".equals(k) && !"type".equals(k) && !"ts".equals(k)) {
                    event.put(k, v);
                }
            });
        }
        String template;
        try {
            template = mapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("could not serialise change event", e);
        }
        Long seq = redis.execute(
                APPEND,
                List.of(keys.job(jobId), keys.jobChanges(jobId)),
                template,
                keys.jobPubChannel(jobId),
                String.valueOf(MAX_CHANGES));
        if (seq == null) {
            throw new IllegalStateException("redis returned no sequence number");
        }
        return seq;
    }
}
