package com.connector.gitcon.dependency;

import com.connector.gitcon.client.MavenCentralClient;
import com.connector.gitcon.dependency.MavenPom.Coordinates;
import com.connector.gitcon.dto.response.SkippedFile;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MavenDependencyResolverTest {

    private static final String DIRECT_ONLY = "Only direct dependencies were checked, not the libraries they bring in";

    private final MavenCentralClient mavenCentral = mock(MavenCentralClient.class);
    private final MavenDependencyResolver resolver = new MavenDependencyResolver(mavenCentral);

    @Test
    void versionComesFromAPropertyAndTestScopeIsDevOnly() {
        ParsedDependencyFile parsed = resolve(pom("app", """
                <properties><lib.version>1.2.3</lib.version></properties>
                <dependencies>
                  <dependency><groupId>org.lib</groupId><artifactId>lib</artifactId>
                    <version>${lib.version}</version></dependency>
                  <dependency><groupId>org.lib</groupId><artifactId>tester</artifactId>
                    <version>2.0</version><scope>test</scope></dependency>
                </dependencies>
                """));

        assertThat(parsed.dependencies()).containsExactly(
                maven("org.lib:lib", "1.2.3", false),
                maven("org.lib:tester", "2.0", true));
        assertThat(reasons(parsed)).containsExactly(DIRECT_ONLY);
    }

    @Test
    void childPropertyOverridesTheVersionManagedByTheParent() {
        mavenCentralHas("parent", """
                <properties><lib.version>1.0</lib.version></properties>
                <dependencyManagement><dependencies>
                  <dependency><groupId>org.lib</groupId><artifactId>lib</artifactId>
                    <version>${lib.version}</version></dependency>
                </dependencies></dependencyManagement>
                """);

        ParsedDependencyFile parsed = resolve(pom("app", parent("parent") + """
                <properties><lib.version>1.1</lib.version></properties>
                """ + dependencyWithoutVersion()));

        assertThat(parsed.dependencies()).containsExactly(maven("org.lib:lib", "1.1", false));
    }

    @Test
    void versionComesFromAnImportedBom() {
        mavenCentralHas("bom", """
                <dependencyManagement><dependencies>
                  <dependency><groupId>org.lib</groupId><artifactId>lib</artifactId>
                    <version>3.0</version></dependency>
                </dependencies></dependencyManagement>
                """);

        ParsedDependencyFile parsed = resolve(pom("app", """
                <dependencyManagement><dependencies>
                  <dependency><groupId>com.example</groupId><artifactId>bom</artifactId>
                    <version>1.0</version><type>pom</type><scope>import</scope></dependency>
                </dependencies></dependencyManagement>
                """ + dependencyWithoutVersion()));

        assertThat(parsed.dependencies()).containsExactly(maven("org.lib:lib", "3.0", false));
    }

    @Test
    void missingParentAndUnknownVersionAreReportedAsSkipped() {
        ParsedDependencyFile parsed = resolve(pom("app", parent("missing") + dependencyWithoutVersion()));

        assertThat(parsed.dependencies()).isEmpty();
        assertThat(reasons(parsed)).containsExactly(
                "Parent com.example:missing:1.0 was not found on Maven Central",
                "No exact version found for org.lib:lib",
                DIRECT_ONLY);
    }

    @Test
    void ownModulesAreNotChecked() {
        String app = pom("app", """
                <dependencies>
                  <dependency><groupId>com.example</groupId><artifactId>core</artifactId>
                    <version>1.0</version></dependency>
                </dependencies>
                """);

        List<ParsedDependencyFile> parsed = resolver.resolve(List.of(
                new RepositoryPom("app/pom.xml", MavenPomParser.parse(app), null),
                new RepositoryPom("core/pom.xml", MavenPomParser.parse(pom("core", "")), null)));

        assertThat(parsed).hasSize(2).allSatisfy(file -> assertThat(file.dependencies()).isEmpty());
    }

    @Test
    void pomWithADoctypeIsRejected() {
        String attack = "<!DOCTYPE project [<!ENTITY file SYSTEM \"file:///etc/passwd\">]>"
                + pom("app", "<description>&file;</description>");

        assertThat(MavenPomParser.parse(attack)).isNull();
    }

    private ParsedDependencyFile resolve(String pom) {
        return resolver.resolve(List.of(new RepositoryPom("pom.xml", MavenPomParser.parse(pom), null))).getFirst();
    }

    private void mavenCentralHas(String artifactId, String content) {
        when(mavenCentral.findPom(new Coordinates("com.example", artifactId, "1.0")))
                .thenReturn(MavenPomParser.parse(pom(artifactId, content)));
    }

    private String pom(String artifactId, String content) {
        return "<project><groupId>com.example</groupId><artifactId>" + artifactId
                + "</artifactId><version>1.0</version>" + content + "</project>";
    }

    private String parent(String artifactId) {
        return "<parent><groupId>com.example</groupId><artifactId>" + artifactId
                + "</artifactId><version>1.0</version></parent>";
    }

    private String dependencyWithoutVersion() {
        return """
                <dependencies>
                  <dependency><groupId>org.lib</groupId><artifactId>lib</artifactId></dependency>
                </dependencies>
                """;
    }

    private Dependency maven(String name, String version, boolean devOnly) {
        return new Dependency("Maven", name, version, devOnly, "pom.xml");
    }

    private List<String> reasons(ParsedDependencyFile parsed) {
        return parsed.skippedFiles().stream().map(SkippedFile::getReason).toList();
    }
}
