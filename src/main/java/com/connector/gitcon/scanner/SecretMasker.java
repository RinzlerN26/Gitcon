package com.connector.gitcon.scanner;

import com.connector.gitcon.dto.response.SecretFinding;

import java.util.Comparator;
import java.util.List;

final class SecretMasker {

    private static final String MASK = "****";
    private static final String HIDDEN_LINE = "[hidden]";
    private static final String HIDDEN_DESCRIPTION = "Possible secret found. Check this line in the file.";

    private SecretMasker() {
    }

    static void mask(List<SecretFinding> findings, List<String> secretValues) {

        if (secretValues.stream().anyMatch(String::isBlank)) {
            findings.forEach(finding -> {
                finding.setLineContext(HIDDEN_LINE);
                finding.setDescription(HIDDEN_DESCRIPTION);
            });
            return;
        }

        List<String> longestFirst = secretValues.stream()
                .distinct()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .toList();

        for (SecretFinding finding : findings) {
            for (String value : longestFirst) {
                finding.setLineContext(maskValue(finding.getLineContext(), value));
                finding.setDescription(maskValue(finding.getDescription(), value));
            }
        }
    }

    private static String maskValue(String text, String value) {

        StringBuilder masked = new StringBuilder();
        int position = 0;
        int start = text.indexOf(value);

        while (start >= 0) {
            int end = start + value.length();

            while (start > position && isTokenCharacter(text.charAt(start - 1))) {
                start--;
            }

            while (end < text.length() && isTokenCharacter(text.charAt(end))) {
                end++;
            }

            masked.append(text, position, start).append(MASK);
            position = end;
            start = text.indexOf(value, position);
        }

        return masked.append(text, position, text.length()).toString();
    }

    private static boolean isTokenCharacter(char character) {
        return Character.isLetterOrDigit(character) || "_-.+/~".indexOf(character) >= 0;
    }
}