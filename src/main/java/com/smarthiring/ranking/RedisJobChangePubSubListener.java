package com.smarthiring.ranking;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

public class RedisJobChangePubSubListener implements MessageListener {

    private final JobSseStreamHub streamHub;

    public RedisJobChangePubSubListener(JobSseStreamHub streamHub) {
        this.streamHub = Objects.requireNonNull(streamHub, "streamHub must not be null");
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        if (message == null || message.getChannel() == null || message.getBody() == null) {
            return;
        }
        String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
        Long jobId = extractJobId(channel);
        if (jobId == null) {
            return;
        }
        String payload = new String(message.getBody(), StandardCharsets.UTF_8);
        streamHub.broadcastRawEvent(jobId, payload);
    }

    public static Long extractJobId(String channel) {
        if (channel == null) {
            return null;
        }
        int jobIdx = channel.lastIndexOf("job:");
        int pubIdx = channel.lastIndexOf(":pub");
        if (jobIdx < 0 || pubIdx <= jobIdx + 4) {
            return null;
        }
        String idPart = channel.substring(jobIdx + 4, pubIdx);
        try {
            return Long.parseLong(idPart);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
