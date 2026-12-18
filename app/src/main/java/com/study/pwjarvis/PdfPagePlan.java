package com.study.pwjarvis;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A one-based, ordered page selection. Each item may have a clockwise rotation. */
final class PdfPagePlan {
    private static final Pattern PART = Pattern.compile("([0-9]+)(?:\\s*-\\s*([0-9]+))?(?:\\s*@\\s*(0|90|180|270))?");
    static final int LIMIT = 20000;
    final int index, degrees;

    private PdfPagePlan(int page, int degrees) {
        index = page - 1;
        this.degrees = degrees;
    }

    static List<PdfPagePlan> parse(String text, int count) {
        if (count < 1 || text == null || text.length() > 32768) throw invalid();
        List<PdfPagePlan> out = new ArrayList<>();
        for (String segment : text.split(",", -1)) {
            Matcher m = PART.matcher(segment.trim());
            if (!m.matches()) throw invalid();
            int start = Integer.parseInt(m.group(1));
            int end = m.group(2) == null ? start : Integer.parseInt(m.group(2));
            int rotation = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
            if (start < 1 || end < 1 || start > count || end > count
                    || Math.abs(end - start) >= LIMIT - out.size()) throw invalid();
            for (int page = start; ; page += start < end ? 1 : -1) {
                out.add(new PdfPagePlan(page, rotation));
                if (page == end) break;
            }
        }
        return out;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Choose valid pages, up to " + LIMIT + " per copy.");
    }

    static long requiredSpace(long bytes) {
        // Reserve space for the private output and PDFBox scratch file.
        long reserve = 8L * 1024 * 1024;
        if (bytes > (Long.MAX_VALUE - reserve) / 2) return Long.MAX_VALUE;
        return reserve + Math.max(0, bytes) * 2;
    }
}
