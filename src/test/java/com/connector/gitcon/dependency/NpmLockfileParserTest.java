package com.connector.gitcon.dependency;

import com.connector.gitcon.dto.response.SkippedFile;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class NpmLockfileParserTest {

    private static final String FILE = "web/package-lock.json";

    private final NpmLockfileParser parser = new NpmLockfileParser(new ObjectMapper());

    @Test
    void scopedNestedAndAliasedPackagesKeepTheirRealNames() {
        ParsedDependencyFile parsed = parse("""
                "node_modules/lodash": {"version": "4.17.20"},
                "node_modules/@babel/core": {"version": "7.0.0"},
                "node_modules/a/node_modules/lodash": {"version": "3.0.0"},
                "node_modules/my-alias": {"name": "real-name", "version": "1.0.0"}
                """);

        assertThat(parsed.dependencies()).containsExactlyInAnyOrder(
                npm("lodash", "4.17.20", false),
                npm("@babel/core", "7.0.0", false),
                npm("lodash", "3.0.0", false),
                npm("real-name", "1.0.0", false));
        assertThat(parsed.skippedFiles()).isEmpty();
    }

    @Test
    void packageUsedInProductionAndDevelopmentCountsAsProduction() {
        ParsedDependencyFile parsed = parse("""
                "node_modules/a/node_modules/shared": {"version": "1.0.0", "dev": true},
                "node_modules/shared": {"version": "1.0.0"},
                "node_modules/only-dev": {"version": "2.0.0", "dev": true}
                """);

        assertThat(parsed.dependencies()).containsExactlyInAnyOrder(
                npm("shared", "1.0.0", false),
                npm("only-dev", "2.0.0", true));
    }

    @Test
    void workspacesAreProjectFoldersAndNotDependencies() {
        ParsedDependencyFile parsed = parse("""
                "": {"name": "root"},
                "packages/ui": {"version": "1.0.0"},
                "node_modules/ui": {"resolved": "packages/ui", "link": true}
                """);

        assertThat(parsed.dependencies()).isEmpty();
        assertThat(parsed.projectFolders()).containsExactlyInAnyOrder("web/", "web/packages/ui/");
    }

    @Test
    void packageWithoutAVersionIsReportedAsSkipped() {
        ParsedDependencyFile parsed = parse("""
                "node_modules/broken": {}
                """);

        assertThat(parsed.dependencies()).isEmpty();
        assertThat(parsed.skippedFiles())
                .containsExactly(new SkippedFile(FILE, "No version found for broken"));
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', value = {
            "{not json, File is not valid JSON",
            "{\"lockfileVersion\": 1}, Old lockfile format" })
    void unreadableLockfileIsReportedAsSkipped(String content, String reason) {
        ParsedDependencyFile parsed = parser.parse(FILE, content);

        assertThat(parsed.dependencies()).isEmpty();
        assertThat(parsed.projectFolders()).isEmpty();
        assertThat(parsed.skippedFiles()).singleElement()
                .satisfies(skipped -> assertThat(skipped.getReason()).startsWith(reason));
    }

    private ParsedDependencyFile parse(String packages) {
        return parser.parse(FILE, "{\"packages\": {" + packages + "}}");
    }

    private Dependency npm(String name, String version, boolean devOnly) {
        return new Dependency("npm", name, version, devOnly, FILE);
    }
}
