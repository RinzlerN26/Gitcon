package com.connector.gitcon.support;

import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

public final class TestPostgres {

    private static final PostgreSQLContainer CONTAINER = new PostgreSQLContainer("postgres:18-alpine");

    static {
        CONTAINER.start();
    }

    private TestPostgres() {
    }

    public static String url(String database) {
        return "jdbc:postgresql://" + CONTAINER.getHost() + ":" + CONTAINER.getMappedPort(5432) + "/" + database;
    }

    public static String defaultUrl() {
        return url(CONTAINER.getDatabaseName());
    }

    public static String username() {
        return CONTAINER.getUsername();
    }

    public static String password() {
        return CONTAINER.getPassword();
    }

    public static String createDatabase(String name) throws SQLException {
        execute(defaultUrl(), "CREATE DATABASE " + name);
        return url(name);
    }

    public static void execute(String url, String... statements) throws SQLException {
        try (Connection connection = DriverManager.getConnection(url, username(), password());
                Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        }
    }
}