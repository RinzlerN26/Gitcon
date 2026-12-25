package com.connector.gitcon.client;

import com.connector.gitcon.exception.AiAnalysisException;
import com.connector.gitcon.exception.UpstreamTimeoutException;
import com.google.genai.Client;
import com.google.genai.errors.ApiException;
import java.util.concurrent.ExecutionException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.time.Duration;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.Future;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class GeminiClient {

  private static final int MAX_ATTEMPTS = 3;

  @Value("${gemini.api-key}")
  private String apiKey;

  @Value("${gemini.model:gemini-2.5-flash}")
  private String model;

  @Value("${gemini.call-timeout}")
  private Duration callTimeout;

  @Value("${gemini.retry-delay}")
  private Duration retryDelay;

  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

  private Client client;

  private synchronized void initializeClient() {
    if (client == null) {
      client = Client.builder()
          .apiKey(apiKey)
          .build();
    }
  }

  public String analyzeForSecrets(String commitContent) {

    try {

      log.info("Starting secrets analysis with Gemini API");

      initializeClient();

      String prompt = buildSecretsDetectionPrompt(commitContent);

      String result = generateWithRetry(prompt);

      log.info("Secrets analysis completed successfully");

      return result;

    } catch (TimeoutException e) {

      log.error("Gemini did not answer within {}", callTimeout);

      throw new UpstreamTimeoutException(
          "AI analysis took too long, scan could not be completed");

    } catch (Exception e) {

      if (e instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }

      log.error("Error analyzing commit for secrets using Gemini", e);

      throw new AiAnalysisException(
          "AI analysis failed, scan could not be completed",
          e);
    }
  }

  private String generateWithRetry(String prompt) throws Exception {

    for (int attempt = 1;; attempt++) {
      try {
        return generateWithinTimeLimit(prompt);
      } catch (ExecutionException e) {

        if (attempt == MAX_ATTEMPTS || !isTemporary(e.getCause())) {
          throw e;
        }

        log.warn("Gemini is busy, attempt {} of {} failed", attempt, MAX_ATTEMPTS);
        Thread.sleep(retryDelay.multipliedBy(attempt));
      }
    }
  }

  private boolean isTemporary(Throwable error) {
    return error instanceof ApiException apiError
        && (apiError.code() == 429 || apiError.code() == 503);
  }

  private String generateWithinTimeLimit(String prompt) throws Exception {

    Future<String> answer = executor.submit(
        () -> client.models.generateContent(model, prompt, null).text());

    try {
      return answer.get(callTimeout.toMillis(), TimeUnit.MILLISECONDS);
    } finally {
      answer.cancel(true);
    }
  }

  private String buildSecretsDetectionPrompt(String content) {

    return """
        You are a cybersecurity expert specializing in secret detection.

        The following content contains newly added or modified lines from a Git commit.

        Analyze ONLY the provided content for exposed secrets such as:
        - GitHub Personal Access Tokens
        - AWS Access Keys
        - AWS Secret Keys
        - Google API Keys
        - Azure Keys
        - JWT Secrets
        - API Keys
        - Access Tokens
        - Passwords
        - Private Keys
        - Connection Strings
        - Other hardcoded credentials

        Rules:
        - Analyze ONLY the provided content.
        - Do NOT invent findings.
        - Do NOT report placeholder values such as:
          - YOUR_API_KEY
          - CHANGE_ME
          - example
          - test
          - dummy
          - localhost
        - Ignore environment variable references such as:
          System.getenv(...)
          process.env.*
          ${API_KEY}
        - Report a finding only when the value appears to be a real secret.
        - Keep descriptions concise and never include any part of the secret in them.
        - Each line starts with its real line number and "| ". This prefix is not part of the code.
        - lineNumber must be copied from the prefix of the line that contains the secret. Do not count lines.
        - lineContext must be an exact copy of that line, without the prefix.
        - secretValue must be an exact copy of only the secret itself, without quotes or surrounding code.
        - Text like [REDACTED_GITHUB_TOKEN] marks a secret that was already found and removed. Do not report it.
        - If a line has a marker and also another secret, report only the other secret.
        - Return ONLY valid JSON.
        - Do not include markdown or code fences.

        Allowed risk levels:
        LOW
        MEDIUM
        HIGH
        CRITICAL

        Allowed secret types:
        GITHUB_TOKEN
        AWS_ACCESS_KEY
        AWS_SECRET_KEY
        GOOGLE_API_KEY
        AZURE_KEY
        JWT_SECRET
        API_KEY
        ACCESS_TOKEN
        PASSWORD
        PRIVATE_KEY
        DATABASE_CONNECTION_STRING
        OTHER_SECRET

        Code:
        ```
        """
        + content +
        """
            ```

            Return exactly this JSON structure:

            {
              "secretsFound": true,
              "riskLevel": "HIGH",
              "findings": [
                {
                  "secretType": "GITHUB_TOKEN",
                  "severity": "HIGH",
                  "description": "Hardcoded GitHub Personal Access Token detected.",
                  "lineContext": "String token = \\"ghp_xxxxxxxxx\\";",
                  "secretValue": "ghp_xxxxxxxxx",
                  "lineNumber": 4,
                  "confidence": "HIGH"
                }
              ]
            }

            If no secrets are found, return:

            {
              "secretsFound": false,
              "riskLevel": "LOW",
              "findings": []
            }
            """;
  }
}