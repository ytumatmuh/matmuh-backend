package com.matmuh.matmuhsite.core.helpers;

public final class SlugGenerator {

    private SlugGenerator() {}

    private static final int MAX_LENGTH = 80;

    static final String TURKISH_LETTERS = "çÇğĞıIİöÖşŞüÜ";
    static final String PLAIN_LETTERS = "ccggiiioossuu";

    private static char fold(char ch) {
        var index = TURKISH_LETTERS.indexOf(ch);
        return index < 0 ? Character.toLowerCase(ch) : PLAIN_LETTERS.charAt(index);
    }

    static String foldLetters(String text) {
        var folded = new StringBuilder(text.length());
        for (char ch : text.toCharArray()) {
            folded.append(fold(ch));
        }
        return folded.toString();
    }

    public static String slugify(String input) {
        if (input == null || input.isBlank()) return "";

        var sb = new StringBuilder(input.length());
        for (char ch : input.toCharArray()) {
            char c = fold(ch);
            if (Character.isLetterOrDigit(c)) {
                sb.append(c);
            } else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '-') {
                sb.append('-');
            }
        }

        var result = sb.toString();
        while (result.startsWith("-")) result = result.substring(1);
        while (result.endsWith("-")) result = result.substring(0, result.length() - 1);

        if (result.length() > MAX_LENGTH) {
            result = result.substring(0, MAX_LENGTH);
            while (result.endsWith("-")) result = result.substring(0, result.length() - 1);
        }
        return result;
    }
}