package com.smarthiring.messaging;

/** Names fixed by the Kafka contract in docs/API_CONTRACT.md. */
public final class Topics {
    /** One accepted application per message. Key: application_id. */
    public static final String APPLICATIONS = "applications";
    /** One re-score request per message. Key: job_id. */
    public static final String RESCORE = "rescore";

    /** Messages that could not be processed are copied to {@code <topic>.dlt}. */
    public static final String DEAD_LETTER_SUFFIX = ".dlt";

    public static final String SCORING_WORKERS_GROUP = "scoring-workers";
    public static final String RESCORE_COORDINATOR_GROUP = "rescore-coordinator";

    /** Kafka header that carries the schema version. The JSON value itself stays exactly as in the contract. */
    public static final String SCHEMA_VERSION_HEADER = "schema-version";

    private Topics() {
    }

    public static String deadLetterOf(String topic) {
        return topic + DEAD_LETTER_SUFFIX;
    }
}
