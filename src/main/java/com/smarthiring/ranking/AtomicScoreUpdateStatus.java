package com.smarthiring.ranking;

public enum AtomicScoreUpdateStatus {
    APPLIED_NEW,
    APPLIED_RESCORE,
    IGNORED_DUPLICATE,
    IGNORED_STALE_VERSION
}
