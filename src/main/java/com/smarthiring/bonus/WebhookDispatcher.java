package com.smarthiring.bonus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;

/**
 * Delivers change events to registered webhooks.
 *
 * <p>Listens to the same Redis pub/sub channels as SSE. Each delivery is an HTTP POST with a JSON body, an
 * {@code X-SmartHiring-Signature: sha256=<hex HMAC of the body with the webhook's secret>} header, 3 s connect and
 * 5 s request timeouts, no redirects, and up to 3 attempts (5xx / network errors only, with backoff). The target host
 * is re-checked against the SSRF rules immediately before sending (DNS can change after registration). Every final
 * outcome is stored in {@code webhook_deliveries}. Work runs on a small bounded pool so slow receivers cannot block
 * the event stream; when the queue is full the delivery is recorded as dropped.
 */
public class WebhookDispatcher implements MessageListener, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);
    private static final Pattern CHANNEL = Pattern.compile("^job:(\\d+):pub$");
    private static final int MAX_ATTEMPTS = 3;

    private final BonusFeaturesService service;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 4, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1000), r -> {
                Thread t = new Thread(r, "webhook-delivery");
                t.setDaemon(true);
                return t;
            }, new ThreadPoolExecutor.AbortPolicy());

    public WebhookDispatcher(BonusFeaturesService service, ObjectMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            Matcher m = CHANNEL.matcher(new String(message.getChannel(), StandardCharsets.UTF_8));
            if (!m.matches()) {
                return;
            }
            long jobId = Long.parseLong(m.group(1));
            JsonNode event = mapper.readTree(message.getBody());
            String type = event.path("type").asText("");
            if (!BonusFeaturesService.ALLOWED_WEBHOOK_EVENTS.contains(type)) {
                return;
            }
            Long seq = event.has("seq") ? event.get("seq").asLong() : null;
            for (BonusFeaturesService.WebhookTarget target : service.targetsFor(jobId, type)) {
                try {
                    pool.execute(() -> deliver(target, jobId, type, seq, event));
                } catch (java.util.concurrent.RejectedExecutionException full) {
                    service.recordDelivery(target.webhookId(), type, seq, 0, null, false, "dropped: delivery queue full");
                }
            }
        } catch (IOException | RuntimeException e) {
            log.warn("could not dispatch webhook event", e);
        }
    }

    void deliver(BonusFeaturesService.WebhookTarget target, long jobId, String type, Long seq, JsonNode event) {
        String body;
        try {
            ObjectNode envelope = mapper.createObjectNode();
            envelope.put("webhook_id", target.webhookId());
            envelope.put("job_id", jobId);
            envelope.put("type", type);
            envelope.set("event", event);
            body = mapper.writeValueAsString(envelope);
        } catch (IOException e) {
            service.recordDelivery(target.webhookId(), type, seq, 0, null, false, "serialisation error");
            return;
        }
        String deliveryId = UUID.randomUUID().toString();
        String signature = "sha256=" + hmac(target.secret(), body);
        Integer lastStatus = null;
        String lastError = null;
        int attempt = 0;
        while (attempt < MAX_ATTEMPTS) {
            attempt++;
            try {
                URI uri = URI.create(target.url());
                service.assertPublicHost(uri.getHost());
                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(5))
                        .header("Content-Type", "application/json")
                        .header("User-Agent", "SmartHiring-Webhooks/1.0")
                        .header("X-SmartHiring-Event", type)
                        .header("X-SmartHiring-Delivery", deliveryId)
                        .header("X-SmartHiring-Signature", signature)
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
                lastStatus = response.statusCode();
                if (lastStatus >= 200 && lastStatus < 300) {
                    service.recordDelivery(target.webhookId(), type, seq, attempt, lastStatus, true, null);
                    return;
                }
                lastError = "HTTP " + lastStatus;
                if (lastStatus < 500) {
                    break; // client errors are not retried
                }
            } catch (IllegalArgumentException blocked) {
                lastError = blocked.getMessage();
                break; // SSRF rule: never retried
            } catch (IOException e) {
                lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                lastError = "interrupted";
                break;
            }
            sleep(500L * attempt);
        }
        service.recordDelivery(target.webhookId(), type, seq, attempt, lastStatus, false, lastError);
    }

    static String hmac(String secret, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void destroy() {
        pool.shutdownNow();
    }
}
