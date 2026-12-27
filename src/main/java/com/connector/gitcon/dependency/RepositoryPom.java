package com.connector.gitcon.dependency;

public record RepositoryPom(String fileName, MavenPom pom, String problem) {
}