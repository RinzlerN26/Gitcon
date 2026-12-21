package com.connector.gitcon.scanner;

import com.connector.gitcon.client.GeminiClient;
import com.connector.gitcon.dto.response.ScanSummary;
import com.connector.gitcon.dto.response.ScannableContent;
import com.connector.gitcon.dto.response.SecretFinding;
import com.connector.gitcon.enums.ScannerType;
import com.connector.gitcon.exception.AiAnalysisException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
public class SecretsScanner implements SecurityScanner {

    private static final Set<String> RISK_LEVELS = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    public static final Pattern PRIVATE_KEY = Pattern.compile(
            "(-----BEGIN [A-Z0-9 ]*PRIVATE KEY(?: BLOCK)?-----)"
                    + "(?:[\\s\\S]*?-----END [A-Z0-9 ]*PRIVATE KEY(?: BLOCK)?-----|[A-Za-z0-9+/=\\s]*)");

    private static final Pattern LINE_PREFIX = Pattern.compile("(?m)^[ \\t]*\\d+\\| ?");

    private final GeminiClient geminiClient;
    private final ObjectMapper objectMapper;

    @Override
    public ScannerType getScannerType() {
        return ScannerType.SECRETS;
    }

    @Override
    public ScanSummary scan(ScannableContent content) {

        String text = content.getContent();

        List<SecretFinding> findings = new ArrayList<>(findPrivateKeys(content));

        if (findings.isEmpty()) {
            return analyze(text, content);
        }

        String remaining = PRIVATE_KEY.matcher(text)
                .replaceAll(match -> "\n".repeat(countNewlines(match.group())));

        if (!remaining.isBlank()) {
            findings.addAll(analyze(remaining, content).getFindings());
        }

        return new ScanSummary(true, "CRITICAL", findings);
    }

    private List<SecretFinding> findPrivateKeys(ScannableContent content) {

        String text = content.getContent();

        return PRIVATE_KEY.matcher(text)
                .results()
                .map(match -> new SecretFinding(
                        content.getFileName(),
                        "PRIVATE_KEY",
                        "CRITICAL",
                        "Private key committed to the repository.",
                        match.group(1),
                        content.realLineNumber(countNewlines(text.substring(0, match.start()))),
                        "HIGH"))
                .toList();
    }

    private int countNewlines(String text) {
        return (int) text.chars().filter(c -> c == '\n').count();
    }

    private ScanSummary analyze(String text, ScannableContent content) {

        String[] lines = text.split("\n", -1);
        StringBuilder numbered = new StringBuilder();

        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isBlank()) {
                numbered.append(content.realLineNumber(i))
                        .append("| ")
                        .append(lines[i])
                        .append("\n");
            }
        }

        return parseResponse(
                geminiClient.analyzeForSecrets(numbered.toString()),
                lines,
                content);
    }

    private Integer resolveLineNumber(
            int reportedLine,
            String lineContext,
            String[] lines,
            ScannableContent content) {

        String quoted = normalize(lineContext.strip().lines().findFirst().orElse(""));

        if (quoted.isEmpty()) {
            return null;
        }

        List<Integer> matches = new ArrayList<>();

        for (int i = 0; i < lines.length; i++) {
            if (normalize(lines[i]).contains(quoted)) {
                matches.add(content.realLineNumber(i));
            }
        }

        if (matches.contains(reportedLine)) {
            return reportedLine;
        }

        return matches.size() == 1 ? matches.get(0) : null;
    }

    private String normalize(String line) {
        return line.replaceAll("\\s+", " ").strip();
    }

    private ScanSummary parseResponse(String analysisResult,
            String[] lines,
            ScannableContent content) {

        String fileName = content.getFileName();

        if (analysisResult == null || analysisResult.isBlank()) {
            throw invalidResponse(fileName, "empty response");
        }

        JsonNode root;

        try {
            root = objectMapper.readTree(
                    analysisResult
                            .replace("```json", "")
                            .replace("```", "")
                            .trim());
        } catch (JsonProcessingException e) {
            throw invalidResponse(fileName, "malformed JSON");
        }

        JsonNode secretsFoundNode = root.path("secretsFound");
        JsonNode findingsNode = root.path("findings");
        String riskLevel = root.path("riskLevel").asText("").toUpperCase(Locale.ROOT);

        if (!secretsFoundNode.isBoolean()
                || !findingsNode.isArray()
                || !RISK_LEVELS.contains(riskLevel)) {
            throw invalidResponse(fileName, "missing or invalid fields");
        }

        boolean secretsFound = secretsFoundNode.asBoolean();

        if (secretsFound && findingsNode.isEmpty()) {
            throw invalidResponse(fileName, "secrets reported without findings");
        }

        List<SecretFinding> findings = new ArrayList<>();

        findingsNode.forEach(node -> {
            String lineContext = LINE_PREFIX.matcher(node.path("lineContext").asText()).replaceAll("");

            findings.add(new SecretFinding(
                    fileName,
                    node.path("secretType").asText(),
                    node.path("severity").asText(),
                    node.path("description").asText(),
                    lineContext,
                    resolveLineNumber(node.path("lineNumber").asInt(0), lineContext, lines, content),
                    node.path("confidence").asText("MEDIUM")));
        });

        return new ScanSummary(
                secretsFound,
                riskLevel,
                findings);
    }

    private AiAnalysisException invalidResponse(String fileName, String reason) {
        log.error("Invalid Gemini response for file {}: {}", fileName, reason);
        return new AiAnalysisException(
                "AI analysis returned an invalid response, scan could not be completed");
    }
}