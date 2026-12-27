package com.connector.gitcon.dependency;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class MavenPomParser {

    private MavenPomParser() {
    }

    public static MavenPom parse(String content) {

        Element project = readRoot(content);
        if (project == null || !"project".equals(project.getTagName())) {
            return null;
        }

        Element parentElement = child(project, "parent");
        MavenPom.Coordinates parent = parentElement == null ? null : coordinatesOf(parentElement);

        String groupId = text(project, "groupId");
        String version = text(project, "version");
        MavenPom.Coordinates coordinates = new MavenPom.Coordinates(
                groupId == null && parent != null ? parent.groupId() : groupId,
                text(project, "artifactId"),
                version == null && parent != null ? parent.version() : version);

        Map<String, String> properties = new HashMap<>();
        for (Element property : children(child(project, "properties"))) {
            properties.put(property.getTagName(), property.getTextContent().strip());
        }

        List<MavenPom.Declaration> profileDependencies = new ArrayList<>();
        for (Element profile : children(child(project, "profiles"))) {
            profileDependencies.addAll(declarations(profile));
        }

        return new MavenPom(
                coordinates,
                parent,
                properties,
                declarations(project),
                profileDependencies,
                declarations(child(project, "dependencyManagement")));
    }

    private static Element readRoot(String content) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);

            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());

            return builder.parse(new InputSource(new StringReader(content.strip()))).getDocumentElement();
        } catch (SAXException e) {
            return null;
        } catch (ParserConfigurationException | IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<MavenPom.Declaration> declarations(Element owner) {

        return children(child(owner, "dependencies")).stream()
                .map(element -> new MavenPom.Declaration(
                        text(element, "groupId"),
                        text(element, "artifactId"),
                        text(element, "version"),
                        text(element, "type") == null ? "jar" : text(element, "type"),
                        text(element, "classifier"),
                        text(element, "scope")))
                .toList();
    }

    private static MavenPom.Coordinates coordinatesOf(Element element) {
        return new MavenPom.Coordinates(
                text(element, "groupId"),
                text(element, "artifactId"),
                text(element, "version"));
    }

    private static String text(Element parent, String name) {

        Element element = child(parent, name);
        if (element == null || element.getTextContent().isBlank()) {
            return null;
        }
        return element.getTextContent().strip();
    }

    private static Element child(Element parent, String name) {
        return children(parent).stream()
                .filter(element -> name.equals(element.getTagName()))
                .findFirst()
                .orElse(null);
    }

    private static List<Element> children(Element parent) {

        List<Element> elements = new ArrayList<>();
        Node node = parent == null ? null : parent.getFirstChild();

        while (node != null) {
            if (node instanceof Element element) {
                elements.add(element);
            }
            node = node.getNextSibling();
        }
        return elements;
    }
}