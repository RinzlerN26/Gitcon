package com.connector.gitcon.dependency;

import com.connector.gitcon.client.MavenCentralClient;
import com.connector.gitcon.dependency.MavenPom.Coordinates;
import com.connector.gitcon.dependency.MavenPom.Declaration;
import com.connector.gitcon.dto.response.SkippedFile;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class MavenDependencyResolver {

    private static final String ECOSYSTEM = "Maven";
    private static final int MAX_PARENTS = 20;
    private static final int MAX_POMS_PER_SCAN = 300;

    private final MavenCentralClient mavenCentralClient;

    public List<ParsedDependencyFile> resolve(List<RepositoryPom> repositoryPoms) {
        Resolution resolution = new Resolution(repositoryPoms);
        return repositoryPoms.stream().map(resolution::resolve).toList();
    }

    private record Project(
            List<Declaration> dependencies,
            Map<String, Declaration> managedDependencies,
            List<Coordinates> imports,
            Coordinates missingParent) {
    }

    private class Resolution {

        private final List<MavenPom> repositoryPoms;
        private final Set<String> ownArtifacts;
        private final Map<Coordinates, MavenPom> loadedPoms = new HashMap<>();
        private final Map<Coordinates, Project> boms = new HashMap<>();

        Resolution(List<RepositoryPom> files) {
            repositoryPoms = files.stream().map(RepositoryPom::pom).filter(Objects::nonNull).toList();
            ownArtifacts = repositoryPoms.stream()
                    .map(pom -> pom.coordinates().groupId() + ":" + pom.coordinates().artifactId())
                    .collect(Collectors.toSet());
        }

        ParsedDependencyFile resolve(RepositoryPom file) {

            String fileName = file.fileName();
            if (file.pom() == null) {
                return new ParsedDependencyFile(
                        List.of(), Set.of(), List.of(new SkippedFile(fileName, file.problem())));
            }

            Project project = createProject(file.pom());
            Map<String, Dependency> dependencies = new LinkedHashMap<>();
            List<SkippedFile> skippedFiles = new ArrayList<>();

            if (project.missingParent() != null) {
                skippedFiles.add(new SkippedFile(fileName,
                        "Parent " + nameOf(project.missingParent()) + " was not found on Maven Central"));
            }

            for (Declaration declaration : project.dependencies()) {
                String name = declaration.groupId() + ":" + declaration.artifactId();
                if (ownArtifacts.contains(name)) {
                    continue;
                }

                Declaration managed = findManaged(project, keyOf(declaration), new HashSet<>());
                String version = declaration.version() == null && managed != null
                        ? managed.version()
                        : declaration.version();
                String scope = declaration.scope() == null && managed != null
                        ? managed.scope()
                        : declaration.scope();

                if (!isExactVersion(version)) {
                    skippedFiles.add(new SkippedFile(fileName, "No exact version found for " + name));
                    continue;
                }

                dependencies.merge(
                        name + "@" + version,
                        new Dependency(ECOSYSTEM, name, version, "test".equals(scope), fileName),
                        (first, second) -> first.devOnly() ? second : first);
            }

            if (!project.dependencies().isEmpty()) {
                skippedFiles.add(new SkippedFile(fileName,
                        "Only direct dependencies were checked, not the libraries they bring in"));
            }

            return new ParsedDependencyFile(List.copyOf(dependencies.values()), Set.of(), skippedFiles);
        }

        private Project createProject(MavenPom pom) {

            List<MavenPom> family = new ArrayList<>(List.of(pom));
            Coordinates parent = pom.parent();

            while (parent != null && family.size() < MAX_PARENTS) {
                MavenPom parentPom = load(parent);
                if (parentPom == null) {
                    break;
                }
                family.add(parentPom);
                parent = parentPom.parent();
            }

            MavenProperties properties = new MavenProperties(family);
            Map<String, Declaration> dependencies = new LinkedHashMap<>();
            Map<String, Declaration> managedDependencies = new LinkedHashMap<>();
            List<Coordinates> imports = new ArrayList<>();

            List<Declaration> declarations = new ArrayList<>(pom.profileDependencies());
            family.forEach(member -> declarations.addAll(member.dependencies()));

            for (Declaration declaration : declarations) {
                Declaration resolved = properties.resolve(declaration);
                dependencies.putIfAbsent(keyOf(resolved) + ":" + resolved.version(), resolved);
            }

            for (MavenPom member : family) {
                for (Declaration declaration : member.managedDependencies()) {
                    Declaration resolved = properties.resolve(declaration);
                    if (resolved.isBomImport()) {
                        imports.add(new Coordinates(
                                resolved.groupId(), resolved.artifactId(), resolved.version()));
                    } else {
                        managedDependencies.putIfAbsent(keyOf(resolved), resolved);
                    }
                }
            }

            return new Project(
                    List.copyOf(dependencies.values()), managedDependencies, imports, parent);
        }

        private Declaration findManaged(Project project, String key, Set<Coordinates> visited) {

            Declaration managed = project.managedDependencies().get(key);
            if (managed != null) {
                return managed;
            }

            for (Coordinates bom : project.imports()) {
                if (!visited.add(bom)) {
                    continue;
                }
                Project bomProject = loadBom(bom);
                managed = bomProject == null ? null : findManaged(bomProject, key, visited);
                if (managed != null) {
                    return managed;
                }
            }
            return null;
        }

        private Project loadBom(Coordinates coordinates) {

            if (!boms.containsKey(coordinates)) {
                MavenPom pom = load(coordinates);
                boms.put(coordinates, pom == null ? null : createProject(pom));
            }
            return boms.get(coordinates);
        }

        private MavenPom load(Coordinates coordinates) {

            for (MavenPom pom : repositoryPoms) {
                if (pom.coordinates().equals(coordinates)) {
                    return pom;
                }
            }

            if (!loadedPoms.containsKey(coordinates)) {
                if (loadedPoms.size() == MAX_POMS_PER_SCAN) {
                    return null;
                }
                loadedPoms.put(coordinates, mavenCentralClient.findPom(coordinates));
            }
            return loadedPoms.get(coordinates);
        }
    }

    private static boolean isExactVersion(String version) {
        return version != null
                && version.matches("[A-Za-z0-9][A-Za-z0-9._+-]*")
                && !"LATEST".equals(version)
                && !"RELEASE".equals(version);
    }

    private static String keyOf(Declaration declaration) {
        return String.join(":",
                declaration.groupId(),
                declaration.artifactId(),
                declaration.type(),
                Objects.toString(declaration.classifier(), ""));
    }

    private static String nameOf(Coordinates coordinates) {
        return coordinates.groupId() + ":" + coordinates.artifactId() + ":" + coordinates.version();
    }
}