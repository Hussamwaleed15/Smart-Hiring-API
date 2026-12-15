package com.smarthiring.messaging;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopicCatalogTests {
    @Test
    void catalogHoldsExactlyTheContractTopicsAndTheirDeadLetterTopics() {
        Set<String> names = TopicCatalog.load().stream().map(TopicSpec::name).collect(Collectors.toSet());
        assertEquals(Set.of(Topics.APPLICATIONS, Topics.RESCORE,
                Topics.deadLetterOf(Topics.APPLICATIONS), Topics.deadLetterOf(Topics.RESCORE)), names);
    }

    @Test
    void applicationsTopicFollowsTheContractRecommendations() {
        TopicSpec applications = TopicCatalog.find(Topics.APPLICATIONS);
        assertEquals(24, applications.partitions());
        assertTrue(applications.maxMessageBytes() >= 256 * 1024, "contract: max.message.bytes must be at least 256 KB");
    }

    @Test
    void rescoreTopicIsReadByOneCoordinator() {
        assertEquals(1, TopicCatalog.find(Topics.RESCORE).partitions());
    }

    @Test
    void everyTopicKeepsMessagesLongEnoughToReplay() {
        long sevenDays = 7L * 24 * 60 * 60 * 1000;
        for (String topic : List.of(Topics.APPLICATIONS, Topics.RESCORE)) {
            assertTrue(TopicCatalog.find(topic).retentionMs() >= sevenDays, topic + " retention");
        }
    }

    @Test
    void deadLetterTopicsKeepMessagesAtLeastAsLongAsTheirSource() {
        for (String topic : List.of(Topics.APPLICATIONS, Topics.RESCORE)) {
            TopicSpec source = TopicCatalog.find(topic);
            TopicSpec deadLetter = TopicCatalog.find(Topics.deadLetterOf(topic));
            assertTrue(deadLetter.retentionMs() >= source.retentionMs(), topic + ".dlt retention");
            assertEquals(source.maxMessageBytes(), deadLetter.maxMessageBytes(), topic + ".dlt must fit every message");
        }
    }

    @Test
    void anUnknownTopicIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> TopicCatalog.find("nope"));
    }

    @Test
    void windowsLineEndingsAreAccepted() {
        String csv = "topic,partitions,replication_factor,retention_ms,max_message_bytes\r\napplications,24,1,1000,1000\r\n";
        assertEquals(24, TopicCatalog.parse(csv).get(0).partitions());
    }

    @Test
    void malformedCatalogsAreRejected() {
        String header = "topic,partitions,replication_factor,retention_ms,max_message_bytes\n";
        assertThrows(IllegalArgumentException.class, () -> TopicCatalog.parse(""));
        assertThrows(IllegalArgumentException.class, () -> TopicCatalog.parse("wrong,header\na,1\n"));
        assertThrows(IllegalArgumentException.class, () -> TopicCatalog.parse(header + "a,1,1,1\n"));
        assertThrows(IllegalArgumentException.class, () -> TopicCatalog.parse(header + "a,x,1,1,1\n"));
        assertThrows(IllegalArgumentException.class, () -> TopicCatalog.parse(header + "a,0,1,1,1\n"));
        assertThrows(IllegalArgumentException.class, () -> TopicCatalog.parse(header + "a,1,1,1,1\na,2,1,1,1\n"));
    }
}
