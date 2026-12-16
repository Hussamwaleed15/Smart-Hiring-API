package com.smarthiring.applications;

public enum EmailReservationStatus {
    RESERVED,
    IDEMPOTENT_REPLAY,
    DUPLICATE_EMAIL
}
