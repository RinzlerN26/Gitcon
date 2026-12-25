package com.connector.gitcon.scanner;

import com.connector.gitcon.dto.response.ScannableContent;
import com.connector.gitcon.dto.response.SecretFinding;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class KnownSecretDetector {

    public record Detection(List<SecretFinding> findings, String redactedText) {
    }

    private record Rule(String type, String severity, String description, Pattern pattern) {

        String marker() {
            return "[REDACTED_" + type + "]";
        }
    }

    private record Hit(int lineIndex, Rule rule) {
    }

    private static final Pattern PRIVATE_KEY = Pattern.compile(
            "(-----BEGIN [A-Z0-9 ]*PRIVATE KEY(?: BLOCK)?-----)"
                    + "(?:[\\s\\S]*?-----END [A-Z0-9 ]*PRIVATE KEY(?: BLOCK)?-----|[A-Za-z0-9+/=\\s]*)");

    private static final Pattern PLACEHOLDER = Pattern.compile(
            "(?i)example|placeholder|dummy|change[_-]?me|your[_-]|(.)\\1{7}");

    private static final List<Rule> RULES = List.of(
            new Rule("DATABASE_CONNECTION_STRING", "CRITICAL",
                    "Connection string with a hardcoded password.",
                    Pattern.compile("(?<![A-Za-z0-9])(?:jdbc:)?"
                            + "(?:postgres(?:ql)?|mysql|mariadb|mongodb(?:\\+srv)?|rediss?|amqps?|sqlserver|mssql)://"
                            + "[^\\s:@/\"'`]*:"
                            + "(?!(?:\\$\\{[^}]*}|\\$\\w+|\\{[^}]*}|<[^>]*>|%s)@)"
                            + "([^\\s@/\"'`]+)@"
                            + "(?!localhost\\b|127\\.0\\.0\\.1\\b)"
                            + "[\\w.-]+(?::\\d+)?(?:/[\\w.-]*)?")),
            new Rule("GITHUB_TOKEN", "HIGH",
                    "Hardcoded GitHub token.",
                    Pattern.compile("(?<![A-Za-z0-9])"
                            + "(gh[pousr]_[A-Za-z0-9_.-]{36,}|github_pat_[A-Za-z0-9_]{22,})")),
            new Rule("AWS_ACCESS_KEY", "HIGH",
                    "Hardcoded AWS access key ID.",
                    Pattern.compile("(?<![A-Za-z0-9])((?:AKIA|ASIA)[A-Z0-9]{16})(?![A-Za-z0-9])")),
            new Rule("GOOGLE_API_KEY", "HIGH",
                    "Hardcoded Google API key.",
                    Pattern.compile("(?<![A-Za-z0-9])(AIza[A-Za-z0-9_-]{35})(?![A-Za-z0-9_-])")),
            new Rule("SLACK_TOKEN", "HIGH",
                    "Hardcoded Slack token.",
                    Pattern.compile("(?<![A-Za-z0-9])(xox[abeoprs]-[A-Za-z0-9-]{10,})")),
            new Rule("STRIPE_KEY", "CRITICAL",
                    "Hardcoded Stripe live key.",
                    Pattern.compile("(?<![A-Za-z0-9])([sr]k_live_[A-Za-z0-9]{16,})")));

    private KnownSecretDetector() {
    }

    public static boolean containsPrivateKey(String text) {
        return PRIVATE_KEY.matcher(text).find();
    }

    public static boolean isMarker(String value) {
        String bare = value.strip().replaceAll("^[\"'`]+|[\"'`]+$", "");
        return RULES.stream().anyMatch(rule -> rule.marker().equals(bare));
    }

    public static Detection detect(ScannableContent content) {

        String original = content.getContent();

        List<SecretFinding> findings = new ArrayList<>(PRIVATE_KEY.matcher(original)
                .results()
                .map(match -> new SecretFinding(
                        content.getFileName(),
                        "PRIVATE_KEY",
                        "CRITICAL",
                        "Private key committed to the repository.",
                        match.group(1),
                        content.realLineNumber(lineIndexAt(original, match.start())),
                        "HIGH"))
                .toList());

        String text = PRIVATE_KEY.matcher(original)
                .replaceAll(match -> "\n".repeat(countNewlines(match.group())));

        List<Hit> hits = new ArrayList<>();

        for (Rule rule : RULES) {
            text = redact(text, rule, hits);
        }

        String[] redactedLines = text.split("\n", -1);

        hits.stream()
                .sorted(Comparator.comparingInt(Hit::lineIndex))
                .map(hit -> new SecretFinding(
                        content.getFileName(),
                        hit.rule().type(),
                        hit.rule().severity(),
                        hit.rule().description(),
                        redactedLines[hit.lineIndex()],
                        content.realLineNumber(hit.lineIndex()),
                        "HIGH"))
                .forEach(findings::add);

        return new Detection(findings, text);
    }

    private static String redact(String text, Rule rule, List<Hit> hits) {

        return rule.pattern().matcher(text).replaceAll((MatchResult match) -> {

            if (PLACEHOLDER.matcher(match.group(1)).find()) {
                return Matcher.quoteReplacement(match.group());
            }

            hits.add(new Hit(lineIndexAt(text, match.start()), rule));

            return Matcher.quoteReplacement(rule.marker());
        });
    }

    private static int lineIndexAt(String text, int position) {
        return countNewlines(text.substring(0, position));
    }

    private static int countNewlines(String text) {
        return (int) text.chars().filter(c -> c == '\n').count();
    }
}