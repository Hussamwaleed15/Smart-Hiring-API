package com.smarthiring.system;

import org.springframework.beans.factory.ObjectProvider;

import javax.sql.DataSource;
import java.sql.Connection;

public final class PostgresDependencyHealthCheck implements DependencyHealthCheck {
    private static final int TIMEOUT_SECONDS = 2;

    private final ObjectProvider<DataSource> dataSourceProvider;

    public PostgresDependencyHealthCheck(ObjectProvider<DataSource> dataSourceProvider) {
        this.dataSourceProvider = dataSourceProvider;
    }

    @Override
    public String name() {
        return "postgres";
    }

    @Override
    public boolean isHealthy() {
        DataSource dataSource = dataSourceProvider.getIfAvailable();
        if (dataSource == null) {
            return false;
        }
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(TIMEOUT_SECONDS);
        } catch (Exception ex) {
            return false;
        }
    }
}
