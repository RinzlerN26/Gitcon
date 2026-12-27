package com.connector.gitcon.dependency;

import java.math.BigInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record SemanticVersion(BigInteger[] numbers, String[] preRelease) implements Comparable<SemanticVersion> {

    private static final Pattern FORMAT = Pattern.compile(
            "v?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:-([0-9A-Za-z.-]+))?(?:\\+.*)?");

    public static SemanticVersion parse(String version) {

        Matcher matcher = FORMAT.matcher(version.strip());
        if (!matcher.matches()) {
            return null;
        }

        BigInteger[] numbers = new BigInteger[3];
        for (int i = 0; i < numbers.length; i++) {
            String number = matcher.group(i + 1);
            numbers[i] = number == null ? BigInteger.ZERO : new BigInteger(number);
        }

        String preRelease = matcher.group(4);
        return new SemanticVersion(numbers, preRelease == null ? new String[0] : preRelease.split("\\."));
    }

    @Override
    public int compareTo(SemanticVersion other) {

        for (int i = 0; i < numbers.length; i++) {
            int result = numbers[i].compareTo(other.numbers[i]);
            if (result != 0) {
                return result;
            }
        }

        if (preRelease.length == 0 || other.preRelease.length == 0) {
            return Boolean.compare(preRelease.length == 0, other.preRelease.length == 0);
        }

        for (int i = 0; i < Math.min(preRelease.length, other.preRelease.length); i++) {
            int result = comparePart(preRelease[i], other.preRelease[i]);
            if (result != 0) {
                return result;
            }
        }

        return Integer.compare(preRelease.length, other.preRelease.length);
    }

    private static int comparePart(String first, String second) {

        boolean firstIsNumber = first.matches("\\d+");
        boolean secondIsNumber = second.matches("\\d+");

        if (firstIsNumber && secondIsNumber) {
            return new BigInteger(first).compareTo(new BigInteger(second));
        }

        if (firstIsNumber != secondIsNumber) {
            return firstIsNumber ? -1 : 1;
        }

        return first.compareTo(second);
    }
}