package com.xglab.streamervoiceanimator;

import android.content.Context;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SensitiveWordFilter {
    private static volatile SensitiveWordFilter instance;
    private final List<Rule> rules;

    private SensitiveWordFilter(Context context) {
        rules = loadRules(context.getApplicationContext());
    }

    static SensitiveWordFilter get(Context context) {
        SensitiveWordFilter current = instance;
        if (current != null) return current;
        synchronized (SensitiveWordFilter.class) {
            if (instance == null) instance = new SensitiveWordFilter(context);
            return instance;
        }
    }

    String prepareForDisplay(String value, boolean finalResult) {
        String normalized = Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFKC);
        String cased = lowercaseLatin(normalized);
        if (finalResult) cased = capitalizeSentenceStarts(cased);
        return filter(cased);
    }

    String filter(String value) {
        String result = value == null ? "" : value;
        for (Rule rule : rules) {
            Matcher matcher = rule.pattern.matcher(result);
            if (!matcher.find()) continue;
            StringBuffer output = new StringBuffer();
            do {
                matcher.appendReplacement(output, Matcher.quoteReplacement(rule.replacement));
            } while (matcher.find());
            matcher.appendTail(output);
            result = output.toString();
        }
        return result;
    }

    private List<Rule> loadRules(Context context) {
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("sensitive_vocabulary.txt"),
                StandardCharsets.UTF_16LE
        ))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] pieces = line.replace("\uFEFF", "").split("[\\u2028\\u2029]");
                for (String piece : pieces) {
                    String value = piece.trim();
                    if (!value.isEmpty()) lines.add(value);
                }
            }
        } catch (IOException ignored) {
            return new ArrayList<>();
        }
        List<WordReplacement> entries = new ArrayList<>();
        String replacement = "【文明用语】";
        for (String line : lines) {
            if (line.matches("^【[^】]+】$")) {
                replacement = line;
            } else {
                entries.add(new WordReplacement(line, replacement));
            }
        }
        List<WordReplacement> compactEntries = new ArrayList<>();
        for (WordReplacement candidate : entries) {
            boolean redundant = false;
            String candidateWord = candidate.word.toLowerCase(Locale.ROOT);
            for (WordReplacement other : entries) {
                if (other != candidate
                        && other.replacement.equals(candidate.replacement)
                        && other.word.length() < candidate.word.length()
                        && candidateWord.contains(other.word.toLowerCase(Locale.ROOT))) {
                    redundant = true;
                    break;
                }
            }
            if (!redundant) compactEntries.add(candidate);
        }
        entries = compactEntries;
        entries.sort((left, right) -> Integer.compare(right.word.length(), left.word.length()));
        List<Rule> compiled = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (WordReplacement entry : entries) {
            String word = entry.word;
            String identity = word.toLowerCase(Locale.ROOT);
            if (seen.contains(identity)) continue;
            seen.add(identity);
            String quoted = Pattern.quote(Normalizer.normalize(word, Normalizer.Form.NFKC));
            boolean latinWord = word.matches("[A-Za-z0-9_]+");
            String expression = latinWord
                    ? "(?<![A-Za-z0-9_])" + quoted + "(?![A-Za-z0-9_])"
                    : quoted;
            compiled.add(new Rule(Pattern.compile(expression,
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE), entry.replacement));
        }
        return compiled;
    }

    private String lowercaseLatin(String value) {
        StringBuilder output = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            output.append(character >= 'A' && character <= 'Z'
                    ? Character.toLowerCase(character) : character);
        }
        return output.toString();
    }

    private String capitalizeSentenceStarts(String value) {
        StringBuilder output = new StringBuilder(value.length());
        boolean sentenceStart = true;
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (sentenceStart && character >= 'a' && character <= 'z') {
                output.append(Character.toUpperCase(character));
                sentenceStart = false;
            } else {
                output.append(character);
                if (Character.isLetterOrDigit(character)) sentenceStart = false;
            }
            if (".!?。！？".indexOf(character) >= 0) sentenceStart = true;
        }
        return output.toString();
    }

    private static final class WordReplacement {
        final String word;
        final String replacement;

        WordReplacement(String word, String replacement) {
            this.word = word;
            this.replacement = replacement;
        }
    }

    private static final class Rule {
        final Pattern pattern;
        final String replacement;

        Rule(Pattern pattern, String replacement) {
            this.pattern = pattern;
            this.replacement = replacement;
        }
    }
}
