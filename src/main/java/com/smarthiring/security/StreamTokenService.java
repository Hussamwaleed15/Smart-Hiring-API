package com.smarthiring.security;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Short-lived, job-scoped tokens for Server-Sent Events.
 *
 * <p>{@code EventSource} cannot send the {@code X-API-Key} header. Instead of putting the API key in the URL (where it
 * ends up in logs and browser history), a recruiter who already authenticated with the header asks for a random token
 * valid for one job and {@value #TTL_SECONDS} seconds, and opens the stream with {@code ?stream_token=}. The token grants
 * read access to that job's stream only.
 */
public class StreamTokenService {

    public static final long TTL_SECONDS = 300;
    private static final Pattern TOKEN = Pattern.compile("^[A-Za-z0-9_-]{32,64}$");
    private final StringRedisTemplate redis;
    private final SecureRandom random = new SecureRandom();

    public StreamTokenService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public String issue(long jobId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redis.opsForValue().set(key(token), Long.toString(jobId), Duration.ofSeconds(TTL_SECONDS));
        return token;
    }

    public boolean isValid(String token, long jobId) {
        if (token == null || !TOKEN.matcher(token).matches()) {
            return false;
        }
        try {
            String stored = redis.opsForValue().get(key(token));
            return Long.toString(jobId).equals(stored);
        } catch (DataAccessException unavailable) {
            return false;
        }
    }

    private static String key(String token) {
        return "sse-token:" + token;
    }
}
