package com.study.pwjarvis;

import org.json.JSONTokener;
import java.util.ArrayDeque;

/** Reads an exact numeric token from a top-level JSON property without matching nested keys. */
final class PdfJsonNumberToken {
    static final int MAX_JSON_LENGTH = 4096;
    private static final int MAX_CONTAINER_DEPTH = 64;
    private PdfJsonNumberToken() {}

    static String findTopLevelNumber(String json, String field) throws Exception {
        if (json == null || field == null) throw new IllegalArgumentException("Missing JSON input");
        if (json.length() > MAX_JSON_LENGTH) throw new IllegalArgumentException("Viewport JSON is too large");
        int pos = skipWhitespace(json, 0);
        if (pos >= json.length() || json.charAt(pos++) != '{') {
            throw new IllegalArgumentException("Expected JSON object");
        }
        String found = null;
        boolean seen = false;
        while (true) {
            pos = skipWhitespace(json, pos);
            if (pos >= json.length()) throw new IllegalArgumentException("Unclosed JSON object");
            if (json.charAt(pos) == '}') {
                pos++;
                break;
            }
            if (json.charAt(pos) != '"') throw new IllegalArgumentException("Expected JSON property");
            int keyEnd = stringEnd(json, pos);
            Object decoded = new JSONTokener(json.substring(pos, keyEnd)).nextValue();
            if (!(decoded instanceof String)) throw new IllegalArgumentException("Invalid JSON property");
            String key = (String) decoded;
            pos = skipWhitespace(json, keyEnd);
            if (pos >= json.length() || json.charAt(pos++) != ':') {
                throw new IllegalArgumentException("Expected property separator");
            }
            pos = skipWhitespace(json, pos);
            int valueStart = pos;
            pos = valueEnd(json, pos);
            if (field.equals(key)) {
                if (seen) throw new IllegalArgumentException("Duplicate integer field: " + field);
                seen = true;
                found = json.substring(valueStart, pos);
            }
            pos = skipWhitespace(json, pos);
            if (pos >= json.length()) throw new IllegalArgumentException("Unclosed JSON object");
            char delimiter = json.charAt(pos++);
            if (delimiter == '}') break;
            if (delimiter != ',') throw new IllegalArgumentException("Expected property delimiter");
        }
        if (skipWhitespace(json, pos) != json.length()) {
            throw new IllegalArgumentException("Trailing JSON content");
        }
        if (found == null || !found.matches("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")) {
            throw new IllegalArgumentException("Expected numeric token: " + field);
        }
        return found;
    }

    private static int skipWhitespace(String text, int pos) {
        while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) pos++;
        return pos;
    }

    private static int stringEnd(String text, int start) {
        if (start >= text.length() || text.charAt(start) != '"') {
            throw new IllegalArgumentException("Expected JSON string");
        }
        for (int pos = start + 1; pos < text.length(); pos++) {
            char value = text.charAt(pos);
            if (value == '\\') {
                if (++pos >= text.length()) throw new IllegalArgumentException("Incomplete escape");
            } else if (value == '"') {
                return pos + 1;
            }
        }
        throw new IllegalArgumentException("Unclosed JSON string");
    }

    private static int valueEnd(String text, int start) {
        if (start >= text.length()) throw new IllegalArgumentException("Missing JSON value");
        char first = text.charAt(start);
        if (first == '"') return stringEnd(text, start);
        if (first != '{' && first != '[') {
            int pos = start;
            while (pos < text.length()) {
                char value = text.charAt(pos);
                if (value == ',' || value == '}' || value == ']' || Character.isWhitespace(value)) break;
                pos++;
            }
            if (pos == start) throw new IllegalArgumentException("Empty JSON value");
            return pos;
        }
        ArrayDeque<Character> expected = new ArrayDeque<>();
        expected.push(first == '{' ? '}' : ']');
        for (int pos = start + 1; pos < text.length();) {
            char value = text.charAt(pos);
            if (value == '"') {
                pos = stringEnd(text, pos);
            } else if (value == '{' || value == '[') {
                if (expected.size() >= MAX_CONTAINER_DEPTH) {
                    throw new IllegalArgumentException("Viewport JSON nesting is too deep");
                }
                expected.push(value == '{' ? '}' : ']');
                pos++;
            } else if (value == '}' || value == ']') {
                if (expected.isEmpty() || expected.pop() != value) {
                    throw new IllegalArgumentException("Mismatched JSON container");
                }
                pos++;
                if (expected.isEmpty()) return pos;
            } else {
                pos++;
            }
        }
        throw new IllegalArgumentException("Unclosed JSON value");
    }
}
