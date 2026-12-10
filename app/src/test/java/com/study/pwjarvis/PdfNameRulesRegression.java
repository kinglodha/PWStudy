package com.study.pwjarvis;

/** Dependency-free regression checks for offline PDF naming and CSV export. */
public final class PdfNameRulesRegression {
    private PdfNameRulesRegression() {}

    private static void equal(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected [" + expected + "] but got [" + actual + "]");
        }
    }

    private static void invalid(String name) {
        try {
            PdfNameRules.validatedName(name);
            throw new AssertionError("Accepted invalid PDF name: " + name);
        } catch (IllegalArgumentException expected) {
            // Invalid names must never reach the rename operation.
        }
    }

    public static void main(String[] args) {
        equal("Unnamed.pdf", PdfNameRules.suggest(null));
        equal("Notes.pdf", PdfNameRules.suggest("Notes.PDF.pdf"));
        equal("Notes.pdf", PdfNameRules.suggest("Notes.pdf [@channel]"));
        equal("Notes.pdf", PdfNameRules.suggest("Notes.pdf @channel"));
        equal("Chapter 1.pdf", PdfNameRules.suggest(" Chapter   1.pdf "));
        equal("Biology.pdf", PdfNameRules.validatedName("Biology"));
        equal("Chemistry.PDF", PdfNameRules.validatedName("Chemistry.PDF"));
        invalid("../escape.pdf");
        invalid("folder/name.pdf");
        invalid(" ");
        invalid(".pdf");
        invalid(".PDF");
        invalid("  .pdf");
        invalid(". .pdf");
        invalid(" ..PDF");
        invalid("a|b.pdf");
        invalid("nested\\\\folder.pdf");
        invalid("line\nfeed.pdf");
        invalid("a:b.pdf");
        invalid("..\\\\secret.pdf");
        // UTF-8 length, not Java char count, governs safe device filenames.
        invalid("अ".repeat(81) + ".pdf");
        equal("नाम.pdf", PdfNameRules.validatedName("नाम"));
        equal("Chapter.PDF", PdfNameRules.validatedName("Chapter.PDF"));
        // Suggestions must fit provider filename byte limits, including the extension.
        String longUnicode = PdfNameRules.suggest("अ".repeat(120));
        if (longUnicode.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 240) {
            throw new AssertionError("Suggested PDF filename exceeds UTF-8 byte limit");
        }
        equal(longUnicode, PdfNameRules.validatedName(longUnicode));
        String emojiName = PdfNameRules.suggest("📚".repeat(100));
        if (emojiName.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 240) {
            throw new AssertionError("Emoji PDF filename exceeds UTF-8 byte limit");
        }
        equal(emojiName, PdfNameRules.validatedName(emojiName));

        equal("Physics", PdfNameRules.subject("Kinematics.pdf", null));
        equal("Chemistry", PdfNameRules.subject("Mole Concept.pdf", null));
        equal("Biology", PdfNameRules.subject("Genetics.pdf", null));
        equal("Physics", PdfNameRules.subject("Chapter 1.pdf", "Study/Phy"));
        equal("Chemistry", PdfNameRules.subject("Chapter 1.pdf", "Study/Che"));
        equal("Biology", PdfNameRules.subject("Chapter 1.pdf", "Study/Bio"));
        equal("Needs review", PdfNameRules.subject("Chapter 1.pdf", "Study/Bio/Che"));
        equal("Needs review", PdfNameRules.subject("Biography.pdf", null));
        equal("Needs review", PdfNameRules.subject("Physics and Chemistry.pdf", null));
        equal("\"' =SUM(1,1)\"", PdfNameRules.csv(" =SUM(1,1)"));
        equal("\"safe\"\"name\"", PdfNameRules.csv("safe\"name"));
        // Spreadsheet importers may ignore invisible prefixes before a formula.
        equal("\"'\uFEFF=1+1\"", PdfNameRules.csv("\uFEFF=1+1"));
        equal("\"'\u200B+SUM(1,2)\"", PdfNameRules.csv("\u200B+SUM(1,2)"));
        equal("\"'\u00A0@SUM(1,2)\"", PdfNameRules.csv("\u00A0@SUM(1,2)"));
        equal("\"'\u200E-1+2\"", PdfNameRules.csv("\u200E-1+2"));
        equal("\"Normal notes\"", PdfNameRules.csv("Normal notes"));
        // Actual control characters must be escaped as text, not treated as safe formulas.
        equal("\"'\t=1+1\"", PdfNameRules.csv("\t=1+1"));
        equal("\"'\r+SUM(1,2)\"", PdfNameRules.csv("\r+SUM(1,2)"));
        equal("\"Normal\tNotes\"", PdfNameRules.csv("Normal\tNotes"));
        // Some spreadsheet importers discard leading control characters.
        equal("\"'\\u000B=1+1\"", PdfNameRules.csv("\\u000B=1+1"));
        equal("\"'\\u0000+SUM(1,2)\"", PdfNameRules.csv("\\u0000+SUM(1,2)"));
        equal("\"Normal\\u000BNotes\"", PdfNameRules.csv("Normal\\u000BNotes"));
        System.out.println("PDF filename and CSV regression checks passed");
    }
}
