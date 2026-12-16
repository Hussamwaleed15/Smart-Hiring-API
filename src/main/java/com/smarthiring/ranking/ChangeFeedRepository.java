package com.smarthiring.ranking;

import java.util.Set;

public interface ChangeFeedRepository {

    boolean jobExists(long jobId);

    ChangeFeedResponse fetchChanges(long jobId, long afterSeq, int limit, Set<String> types);

    JobStreamStats readJobStreamStats(long jobId);
}
