package com.connector.gitcon.dependency;

import com.connector.gitcon.dependency.MavenPom.Coordinates;
import com.connector.gitcon.dependency.MavenPom.Declaration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MavenProperties {

    private static final Pattern REFERENCE = Pattern.compile("\\$\\{([^${}]+)}");
    private static final int MAX_LENGTH = 500;
    private static final int MAX_ROUNDS = 10;

    private final Map<String, String> values = new HashMap<>();

    public MavenProperties(List<MavenPom> family) {

        for (MavenPom pom : family.reversed()) {
            values.putAll(pom.properties());
        }

        MavenPom pom = family.getFirst();
        for (String prefix : List.of("project.", "pom.")) {
            addCoordinates(prefix, pom.coordinates());
            if (pom.parent() != null) {
                addCoordinates(prefix + "parent.", pom.parent());
            }
        }
    }

    public Declaration resolve(Declaration declaration) {
        return new Declaration(
                resolve(declaration.groupId()),
                resolve(declaration.artifactId()),
                resolve(declaration.version()),
                resolve(declaration.type()),
                resolve(declaration.classifier()),
                resolve(declaration.scope()));
    }

    private void addCoordinates(String prefix, Coordinates coordinates) {
        putIfPresent(prefix + "groupId", coordinates.groupId());
        putIfPresent(prefix + "artifactId", coordinates.artifactId());
        putIfPresent(prefix + "version", coordinates.version());
    }

    private void putIfPresent(String name, String value) {
        if (value != null) {
            values.put(name, value);
        }
    }

    private String resolve(String text) {

        String resolved = text;

        for (int round = 0; round < MAX_ROUNDS && resolved != null && resolved.contains("${"); round++) {
            String next = replaceReferences(resolved);
            if (next.equals(resolved)) {
                break;
            }
            resolved = next;
        }
        return resolved;
    }

    private String replaceReferences(String text) {

        Matcher matcher = REFERENCE.matcher(text);
        StringBuilder result = new StringBuilder();
        int end = 0;

        while (matcher.find()) {
            String value = values.getOrDefault(matcher.group(1), matcher.group());
            if (result.length() + value.length() > MAX_LENGTH) {
                return text;
            }
            result.append(text, end, matcher.start()).append(value);
            end = matcher.end();
        }
        return result.append(text, end, text.length()).toString();
    }
}