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
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
public class SecretsScanner implements SecurityScanner {

    private static final List<String> RISK_LEVELS = List.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    private static final Pattern LINE_PREFIX = Pattern.compile("(?m)^[ \\t]*\\d+\\| ?");

    private final GeminiClient geminiClient;
    private final ObjectMapper objectMapper;

    private record AiAnalysis(String riskLevel, List<SecretFinding> findings, List<String> secretValues) {
    }

    @Override
    public ScannerType getScannerType() {
        return ScannerType.SECRETS;
    }

    @Override
    public ScanSummary scan(ScannableContent content) {

        KnownSecretDetector.Detection known = KnownSecretDetector.detect(content);

        List<SecretFinding> findings = new ArrayList<>(known.findings());
        String riskLevel = "LOW";

        for (SecretFinding finding : findings) {
            riskLevel = higherRisk(riskLevel, finding.getSeverity());
        }

        if (!known.redactedText().isBlank()) {
            AiAnalysis analysis = analyze(known.redactedText(), content);
            findings.addAll(analysis.findings());
            riskLevel = higherRisk(riskLevel, analysis.riskLevel());
            SecretMasker.mask(findings, analysis.secretValues());
        }

        return new ScanSummary(!findings.isEmpty(), riskLevel, findings);
    }

    private String higherRisk(String first, String second) {
        return RISK_LEVELS.indexOf(first) >= RISK_LEVELS.indexOf(second) ? first : second;
    }

    private AiAnalysis analyze(String text, ScannableContent content) {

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

    private AiAnalysis parseResponse(String analysisResult,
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
        List<String> secretValues = new ArrayList<>();

        findingsNode.forEach(node -> {
            String secretValue = node.path("secretValue").asText().strip();

            if (KnownSecretDetector.isMarker(secretValue)) {
                return;
            }

            String lineContext = LINE_PREFIX.matcher(node.path("lineContext").asText()).replaceAll("");

            boolean canBeMasked = lineContext.contains(secretValue)
                    && Arrays.stream(lines).anyMatch(line -> line.contains(secretValue));

            secretValues.add(canBeMasked ? secretValue : "");

            findings.add(new SecretFinding(
                    fileName,
                    node.path("secretType").asText(),
                    node.path("severity").asText(),
                    node.path("description").asText(),
                    lineContext,
                    resolveLineNumber(node.path("lineNumber").asInt(0), lineContext, lines, content),
                    node.path("confidence").asText("MEDIUM")));
        });

        boolean onlyKnownSecrets = secretsFound && findings.isEmpty();

        return new AiAnalysis(
                onlyKnownSecrets ? "LOW" : riskLevel,
                findings,
                secretValues);
    }

    private AiAnalysisException invalidResponse(String fileName, String reason) {
        log.error("Invalid Gemini response for file {}: {}", fileName, reason);
        return new AiAnalysisException(
                "AI analysis returned an invalid response, scan could not be completed");
    }
}