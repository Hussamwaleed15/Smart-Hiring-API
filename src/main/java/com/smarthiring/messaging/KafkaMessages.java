package com.smarthiring.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;

import java.nio.charset.StandardCharsets;

/** Builds the records of the two topics and reads them back. Key and header rules live here. */
public final class KafkaMessages {
    private KafkaMessages() {
    }

    /** Topic {@code applications}, key {@code application_id}, header {@code schema-version=1}. */
    public static ProducerRecord<String, byte[]> applicationRecord(ApplicationMessage message) {
        return withVersion(new ProducerRecord<>(Topics.APPLICATIONS, message.applicationId(),
                MessageCodec.encode(message)));
    }

    /** Topic {@code rescore}, key {@code job_id}, header {@code schema-version=1}. */
    public static ProducerRecord<String, byte[]> rescoreRecord(RescoreMessage message) {
        return withVersion(new ProducerRecord<>(Topics.RESCORE, Long.toString(message.jobId()),
                MessageCodec.encode(message)));
    }

    public static ApplicationMessage readApplication(ConsumerRecord<String, byte[]> record) {
        MessageCodec.requireSupportedVersion(schemaVersionOf(record));
        return MessageCodec.decodeApplication(record.value());
    }

    public static RescoreMessage readRescore(ConsumerRecord<String, byte[]> record) {
        MessageCodec.requireSupportedVersion(schemaVersionOf(record));
        return MessageCodec.decodeRescore(record.value());
    }

    /** The schema version of a record, or null when the producer did not send the header. */
    public static String schemaVersionOf(ConsumerRecord<String, byte[]> record) {
        Header header = record.headers().lastHeader(Topics.SCHEMA_VERSION_HEADER);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    private static ProducerRecord<String, byte[]> withVersion(ProducerRecord<String, byte[]> record) {
        record.headers().add(Topics.SCHEMA_VERSION_HEADER,
                Integer.toString(MessageCodec.SCHEMA_VERSION).getBytes(StandardCharsets.UTF_8));
        return record;
    }
}
