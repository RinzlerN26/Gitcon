package com.connector.gitcon.dependency;

public record Dependency(
        String ecosystem,
        String name,
        String version,
        boolean devOnly,
        String fileName) {
}