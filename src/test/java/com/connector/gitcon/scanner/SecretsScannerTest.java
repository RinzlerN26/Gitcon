package com.connector.gitcon.scanner;

import com.connector.gitcon.client.GeminiClient;
import com.connector.gitcon.dto.response.ScanSummary;
import com.connector.gitcon.dto.response.ScannableContent;
import com.connector.gitcon.dto.response.SecretFinding;
import com.connector.gitcon.exception.AiAnalysisException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SecretsScannerTest {

    private static final String CLEAN = "{\"secretsFound\":false,\"riskLevel\":\"LOW\",\"findings\":[]}";
    private static final String KEY = "-----BEGIN " + "PRIVATE KEY-----\nMIIsecretbody\n-----END " + "PRIVATE KEY-----";

    private final GeminiClient gemini = mock(GeminiClient.class);
    private final SecretsScanner scanner = new SecretsScanner(gemini, new ObjectMapper());

    @Test
    void linesAreSentWithTheirRealNumbers() {
        when(gemini.analyzeForSecrets(anyString())).thenReturn(CLEAN);

        ScanSummary summary = scanner.scan(content("a = 1\nb = 2\n", 7, 42));

        assertThat(sentToGemini()).isEqualTo("7| a = 1\n42| b = 2\n");
        assertThat(summary.isSecretsFound()).isFalse();
    }

    @Test
    void privateKeyIsFoundLocallyAndNeverSentToGemini() {
        when(gemini.analyzeForSecrets(anyString())).thenReturn(CLEAN);

        ScanSummary summary = scanner.scan(content("before\n" + KEY + "\nafter\n", 10, 11, 12, 13, 14));

        assertThat(sentToGemini()).contains("10| before", "14| after")
                .doesNotContain("PRIVATE KEY", "MIIsecretbody");
        assertThat(summary.getRiskLevel()).isEqualTo("CRITICAL");
        assertThat(summary.getFindings()).singleElement().satisfies(finding -> {
            assertThat(finding.getSecretType()).isEqualTo("PRIVATE_KEY");
            assertThat(finding.getLineNumber()).isEqualTo(11);
            assertThat(finding.getLineContext()).doesNotContain("MIIsecretbody");
        });
    }

    @Test
    void fileWithOnlyAPrivateKeyDoesNotNeedGemini() {
        assertThat(scanner.scan(content(KEY, 1, 2, 3)).getFindings()).hasSize(1);
        verifyNoInteractions(gemini);
    }

    @ParameterizedTest(name = "reported line {0} with \"{1}\" -> {2}")
    @CsvSource(nullValues = "unknown", quoteCharacter = '`', value = {
            "20, token = 'x', 20",
            "30, token = 'x', 30",
            "99, token = 'x', unknown",
            "99, unique = 'y', 40",
            "40, 40| unique = 'y', 40",
            "20, not in the file, unknown" })
    void reportedLineIsCheckedAgainstTheCode(int reported, String lineContext, Integer expected) {
        when(gemini.analyzeForSecrets(anyString())).thenReturn("""
                {"secretsFound":true,"riskLevel":"HIGH","findings":[{"secretType":"API_KEY","severity":"HIGH",
                "description":"d","lineContext":"%s","lineNumber":%d,"confidence":"HIGH"}]}
                """.formatted(lineContext, reported));

        ScanSummary summary = scanner.scan(content("token = 'x'\ntoken = 'x'\nunique = 'y'\n", 20, 30, 40));

        assertThat(summary.getFindings()).singleElement()
                .extracting(SecretFinding::getLineNumber).isEqualTo(expected);
    }

    @Test
    void answerInsideACodeFenceIsAccepted() {
        when(gemini.analyzeForSecrets(anyString())).thenReturn("```json\n" + CLEAN + "\n```");

        assertThat(scanner.scan(content("a = 1\n", 1)).isSecretsFound()).isFalse();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "",
            "No secrets found.",
            "{\"secretsFound\":false",
            "{}",
            "{\"secretsFound\":\"no\",\"riskLevel\":\"LOW\",\"findings\":[]}",
            "{\"secretsFound\":false,\"riskLevel\":\"NONE\",\"findings\":[]}",
            "{\"secretsFound\":true,\"riskLevel\":\"HIGH\",\"findings\":[]}" })
    void unusableAnswerFailsTheScan(String answer) {
        when(gemini.analyzeForSecrets(anyString())).thenReturn(answer);

        assertThatThrownBy(() -> scanner.scan(content("a = 1\n", 1))).isInstanceOf(AiAnalysisException.class);
    }

    private String sentToGemini() {
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(gemini).analyzeForSecrets(prompt.capture());
        return prompt.getValue();
    }

    private ScannableContent content(String text, Integer... lineNumbers) {
        return ScannableContent.builder()
                .fileName("app.py")
                .content(text)
                .lineNumbers(List.of(lineNumbers))
                .build();
    }
}