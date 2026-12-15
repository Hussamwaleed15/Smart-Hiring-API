package com.smarthiring.redis;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisKeySchemaTests {

    @Test
    void defaultSchemaMatchesOfficialApiContractKeysVerbatim() {
        RedisKeySchema schema = RedisKeySchema.DEFAULT;

        assertThat(schema.job(2001L)).isEqualTo("job:2001");
        assertThat(schema.jobRank(2001L)).isEqualTo("job:2001:rank");
        assertThat(schema.jobEmails(2001L)).isEqualTo("job:2001:emails");
        assertThat(schema.jobChanges(2001L)).isEqualTo("job:2001:changes");
        assertThat(schema.jobHistogram(2001L)).isEqualTo("job:2001:hist");
        assertThat(schema.jobSkills(2001L)).isEqualTo("job:2001:skills");
        assertThat(schema.jobTop(2001L)).isEqualTo("job:2001:top");
        assertThat(schema.jobPubChannel(2001L)).isEqualTo("job:2001:pub");
        assertThat(schema.application("app-01")).isEqualTo("app:app-01");
        assertThat(schema.jobsIds()).isEqualTo("jobs:ids");
        assertThat(schema.jobsOpen()).isEqualTo("jobs:open");
    }

    @Test
    void customPrefixNamespacesAllKeysCleanly() {
        RedisKeySchema schema = new RedisKeySchema("env1");

        assertThat(schema.prefix()).isEqualTo("env1:");
        assertThat(schema.job(42L)).isEqualTo("env1:job:42");
        assertThat(schema.application("a-9")).isEqualTo("env1:app:a-9");
        assertThat(schema.jobsIds()).isEqualTo("env1:jobs:ids");
        assertThat(schema.jobsOpen()).isEqualTo("env1:jobs:open");
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, -999L})
    void nonPositiveJobIdsAreRejected(long invalidJobId) {
        assertThatThrownBy(() -> RedisKeySchema.DEFAULT.job(invalidJobId))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "app id", "app:123"})
    void invalidApplicationIdsAreRejected(String invalidAppId) {
        assertThatThrownBy(() -> RedisKeySchema.DEFAULT.application(invalidAppId))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void whitespaceInPrefixIsRejected() {
        assertThatThrownBy(() -> new RedisKeySchema("bad prefix"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
