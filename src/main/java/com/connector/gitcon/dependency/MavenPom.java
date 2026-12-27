package com.connector.gitcon.dependency;

import java.util.List;
import java.util.Map;

public record MavenPom(
        Coordinates coordinates,
        Coordinates parent,
        Map<String, String> properties,
        List<Declaration> dependencies,
        List<Declaration> profileDependencies,
        List<Declaration> managedDependencies) {

    public record Coordinates(String groupId, String artifactId, String version) {
    }

    public record Declaration(
            String groupId,
            String artifactId,
            String version,
            String type,
            String classifier,
            String scope) {

        public boolean isBomImport() {
            return "import".equals(scope) && "pom".equals(type);
        }
    }
}