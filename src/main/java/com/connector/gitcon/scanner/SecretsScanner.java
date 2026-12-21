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

@Slf4j
@Component
@RequiredArgsConstructor
public class SecretsScanner implements SecurityScanner {

    private static final Set<String> RISK_LEVELS = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    private final GeminiClient geminiClient;
    private final ObjectMapper objectMapper;

    @Override
    public ScannerType getScannerType() {
        return ScannerType.SECRETS;
    }

    @Override
    public ScanSummary scan(ScannableContent content) {

        String response = geminiClient.analyzeForSecrets(content.getContent());

        return parseResponse(response, content.getFileName());
    }

    private ScanSummary parseResponse(String analysisResult,
            String fileName) {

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

        findingsNode.forEach(node -> findings.add(
                new SecretFinding(
                        fileName,
                        node.path("secretType").asText(),
                        node.path("severity").asText(),
                        node.path("description").asText(),
                        node.path("lineContext").asText(),
                        node.path("lineNumber").asInt(0),
                        node.path("confidence").asText("MEDIUM"))));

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