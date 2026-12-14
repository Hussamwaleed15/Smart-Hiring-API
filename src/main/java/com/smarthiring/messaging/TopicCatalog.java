package com.smarthiring.messaging;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The single list of topics. Docker Compose creates the topics from the same file
 * ({@code docker/kafka-init.sh}), so Java and the broker cannot disagree.
 */
public final class TopicCatalog {
    public static final String RESOURCE = "/kafka/topics.csv";
    private static final String HEADER = "topic,partitions,replication_factor,retention_ms,max_message_bytes";

    private TopicCatalog() {
    }

    public static List<TopicSpec> load() {
        try (InputStream stream = TopicCatalog.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) {
                throw new IllegalStateException("Missing resource " + RESOURCE);
            }
            return parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read " + RESOURCE, exception);
        }
    }

    public static TopicSpec find(String topic) {
        return load().stream()
                .filter(spec -> spec.name().equals(topic))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown topic: " + topic));
    }

    static List<TopicSpec> parse(String csv) {
        List<String> lines = csv.replace("\r", "").lines().filter(line -> !line.isBlank()).toList();
        if (lines.isEmpty() || !lines.get(0).equals(HEADER)) {
            throw new IllegalArgumentException("topics.csv must start with: " + HEADER);
        }
        List<TopicSpec> specs = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] columns = line.split(",", -1);
            if (columns.length != 5) {
                throw new IllegalArgumentException("Expected 5 columns: " + line);
            }
            try {
                TopicSpec spec = new TopicSpec(columns[0].trim(), Integer.parseInt(columns[1].trim()),
                        Integer.parseInt(columns[2].trim()), Long.parseLong(columns[3].trim()),
                        Integer.parseInt(columns[4].trim()));
                if (!names.add(spec.name())) {
                    throw new IllegalArgumentException("Duplicate topic: " + spec.name());
                }
                specs.add(spec);
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("Not a number in: " + line, exception);
            }
        }
        return List.copyOf(specs);
    }
}
