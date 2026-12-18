package com.study.pwjarvis;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Conservative filename suggestions. Nothing is applied without user approval. */
public final class PdfNameRules {
    private PdfNameRules() {}

    private static final Pattern PHYSICS = Pattern.compile(
            "\\b(physics|mechanics|kinematics|thermodynamics|electrostatics|optics|magnetism|gravitation|saleem|phy)\\b");
    private static final Pattern CHEMISTRY = Pattern.compile(
            "\\b(chemistry|organic|inorganic|stoichiometry|mole concept|chemical bonding|periodic table|hydrocarbons|redox|periodicity|chem|che)\\b");
    private static final Pattern BIOLOGY = Pattern.compile(
            "\\b(biology|botany|zoology|biomolecules|photosynthesis|respiration|genetics|cell the unit of life|plant kingdom|animal kingdom|living world|biological classification|structural organisation in animals|bio)\\b");

    public static String suggest(String name) {
        if (name == null) return "Unnamed.pdf";
        String cleaned = Normalizer.normalize(name, Normalizer.Form.NFC).trim();
        cleaned = cleaned.replaceAll("(?i)(\\.pdf)+$", "");
        cleaned = cleaned.replaceAll("\\[\\s*@[^\\]]+\\]", " ");
        cleaned = cleaned.replaceAll("(?<!\\w)@[\\w.]+", " ");
        cleaned = cleaned.replaceAll("[\\p{Cntrl}/\\\\:*?\"<>|]", " ");
        cleaned = cleaned.replaceAll("\\s+", " ").trim();
        // Removing trailing channel tags can expose an existing .pdf extension.
        // Strip it again so suggestions never become Notes.pdf.pdf.
        cleaned = cleaned.replaceAll("(?i)(\\.pdf)+$", "");
        if (cleaned.length() > 120) {
            int end = 120;
            if (Character.isHighSurrogate(cleaned.charAt(end - 1))) end--;
            cleaned = cleaned.substring(0, end).trim();
        }
        // Android document providers commonly enforce byte-length filename limits.
        // Reserve space for the extension and truncate at Unicode code-point boundaries.
        int byteLimit = 240 - ".pdf".getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        while (cleaned.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > byteLimit) {
            cleaned = cleaned.substring(0, cleaned.offsetByCodePoints(cleaned.length(), -1));
        }
        if (cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..")) {
            cleaned = "Unnamed";
        }
        return cleaned + ".pdf";
    }

    public static String subject(String name, String location) {
        String value = ((location == null ? "" : location) + " " +
                (name == null ? "" : name)).toLowerCase(Locale.ROOT);
        value = value.replace('_', ' ').replace('-', ' ');
        boolean physics = PHYSICS.matcher(value).find();
        boolean chemistry = CHEMISTRY.matcher(value).find();
        boolean biology = BIOLOGY.matcher(value).find();
        int matches = (physics ? 1 : 0) + (chemistry ? 1 : 0) + (biology ? 1 : 0);
        if (matches != 1) return "Needs review";
        return physics ? "Physics" : chemistry ? "Chemistry" : "Biology";
    }

    public static String validatedName(String value) {
        if (value == null) throw new IllegalArgumentException("Enter a filename");
        String name = value.trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..") ||
                name.equalsIgnoreCase(".pdf") ||
                name.matches(".*[\\p{Cntrl}/\\\\:*?\"<>|].*")) {
            throw new IllegalArgumentException("Invalid filename");
        }
        // A suffix alone (including whitespace before it) is not a document name.
        String base = name.toLowerCase(Locale.ROOT).endsWith(".pdf")
                ? name.substring(0, name.length() - 4).trim() : name;
        if (base.isEmpty() || base.equals(".") || base.equals(".."))
            throw new IllegalArgumentException("Missing PDF filename");
        if (!name.toLowerCase(Locale.ROOT).endsWith(".pdf")) name += ".pdf";
        if (name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 240) {
            throw new IllegalArgumentException("Filename is too long");
        }
        return name;
    }

    public static String csv(String value) {
        String s = value == null ? "" : value;
        // Treat invisible Unicode format marks and whitespace as potential formula
        // prefixes. Spreadsheet importers disagree about which marks they ignore.
        int first = 0;
        while (first < s.length()) {
            int cp = s.codePointAt(first);
            if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp)
                    && !Character.isISOControl(cp)
                    && Character.getType(cp) != Character.FORMAT) break;
            first += Character.charCount(cp);
        }
        if (first < s.length() && "=+@-".indexOf(s.charAt(first)) >= 0
                || s.startsWith("\t") || s.startsWith("\r")) {
            s = "'" + s;
        }
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
}
