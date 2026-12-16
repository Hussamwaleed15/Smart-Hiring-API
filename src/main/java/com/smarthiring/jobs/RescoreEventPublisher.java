package com.smarthiring.jobs;

public interface RescoreEventPublisher {
    void publish(long jobId, int version);
}
