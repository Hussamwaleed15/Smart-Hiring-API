package com.smarthiring.system;

public interface DependencyHealthCheck {
    String name();

    boolean isHealthy();
}
