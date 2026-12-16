package com.smarthiring.applications;

import com.smarthiring.messaging.ApplicationMessage;

public interface ApplicationEventPublisher {
    void publish(ApplicationMessage message);
}
