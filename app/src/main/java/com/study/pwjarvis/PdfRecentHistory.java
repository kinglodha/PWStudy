package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import java.util.*;

/** Device-local history shared by the reader, home and PDF library. */
public final class PdfRecentHistory {
    private PdfRecentHistory() {}
    private static final int MAX_ID_LENGTH = 8192;
    private static final int MAX_DISPLAY_NAME_LENGTH = 512;

    /** Bound untrusted provider titles and remove control characters before UI/storage use. */
    static String safeDisplayName(String value) {
        if (value == null) return null;
        StringBuilder cleaned = new StringBuilder(Math.min(value.length(), MAX_DISPLAY_NAME_LENGTH));
        for (int offset = 0; offset < value.length() && cleaned.length() < MAX_DISPLAY_NAME_LENGTH;) {
            int codePoint = value.codePointAt(offset);
            int width = Character.charCount(codePoint);
            offset += width;
            // A provider may return malformed UTF-16. Drop isolated surrogate
            // code units so stored titles remain valid Unicode strings.
            if (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE) continue;
            if (Character.isISOControl(codePoint)) continue;
            if (cleaned.length() + width > MAX_DISPLAY_NAME_LENGTH) break;
            cleaned.appendCodePoint(codePoint);
        }
        String result = cleaned.toString().trim();
        return result.isEmpty() ? null : result;
    }
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("pdf_manager", Context.MODE_PRIVATE);
    }

    /** Accept device-local paths and document URIs, never arbitrary URL schemes. */
    private static boolean validId(String id) {
        if (id == null || id.isEmpty() || id.length() > MAX_ID_LENGTH) return false;
        // Reject malformed identifiers before handing them to a document provider.
        // NUL/control characters can make file and URI operations fail later.
        for (int i = 0; i < id.length(); i++) {
            char ch = id.charAt(i);
            if (ch < 0x20 || ch == 0x7f) return false;
            // Document IDs are persisted and later passed to URI/provider APIs.
            // Reject isolated UTF-16 surrogates, but preserve valid supplementary
            // characters such as emoji in legitimate document paths.
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= id.length() || !Character.isLowSurrogate(id.charAt(i + 1))) return false;
                i++;
            } else if (Character.isLowSurrogate(ch)) {
                return false;
            }
        }
        // Double-leading slashes are ambiguous with authority-style paths.
        if (id.startsWith("//")) return false;
        try {
            // Encoded control bytes are just as unsafe as literal controls when
            // a provider decodes the URI before opening a document.
            String decoded = id;
            // Providers may decode percent escapes more than once. Reject nested
            // encoded controls (for example %2500) before persisting history.
            // Bound decoding to avoid untrusted, deeply nested identifiers.
            for (int depth = 0; depth < 4; depth++) {
                String next = Uri.decode(decoded);
                for (int i = 0; i < next.length(); i++) {
                    char ch = next.charAt(i);
                    if (ch < 0x20 || ch == 0x7f) return false;
                }
                if (next.equals(decoded)) break;
                decoded = next;
            }
            // An encoded leading slash can turn a local path into an
            // authority-style //path after a provider decodes it. Reject that
            // ambiguity at every supported decoding depth.
            // Reject identifiers whose escape layers exceed the inspection limit.
            // Otherwise a provider that decodes once more could uncover a NUL
            // or an authority-style path hidden behind deeply nested escapes.
            if (!Uri.decode(decoded).equals(decoded)) return false;
            if (decoded.startsWith("//")) return false;
            // Apply decoded-character checks to absolute local paths too.
            // Previously /folder/%00.pdf bypassed this validation.
            // Reject directory identifiers even when the final slash is encoded.
            if (id.startsWith("/")) return id.length() > 1 && !decoded.endsWith("/");
            Uri uri = Uri.parse(id);
            String scheme = uri.getScheme();
            if ("content".equalsIgnoreCase(scheme)) {
                // A bare provider authority is not a PDF document identifier.
                // Do not persist it as a Recent PDF that cannot be opened.
                String path = uri.getPath();
                // Providers may encode directory suffixes in the document path.
                // Decode the path separately so query/fragment text cannot hide it.
                if (path != null) {
                    for (int depth = 1; depth < 4 && path.indexOf('%') >= 0; depth++) {
                        path = Uri.decode(path);
                    }
                }
                return uri.getAuthority() != null && !uri.getAuthority().isEmpty()
                    && path != null && !path.isEmpty() && !"/".equals(path)
                    && !path.startsWith("//") && !path.endsWith("/");
            }
            if ("file".equalsIgnoreCase(scheme)) {
                // Local PDF history must never accept remote file authorities or
                // relative paths masquerading as device files.
                String authority = uri.getAuthority();
                String path = uri.getPath();
                if ((authority != null && !authority.isEmpty()) || path == null) return false;
                // getPath() has decoded one layer and excluded any query or fragment.
                // Apply the same four-layer limit to the path alone. A slash in a
                // query must neither disguise a directory nor hide a valid file.
                for (int depth = 1; depth < 4 && path.indexOf('%') >= 0; depth++) {
                    path = Uri.decode(path);
                }
                return path.startsWith("/") && path.length() > 1
                    && !path.startsWith("//") && !path.endsWith("/");
            }
            return false;
        } catch (RuntimeException error) {
            return false;
        }
    }

    /** Shared guard for other PDF metadata stores keyed by the same document ID. */
    static boolean isValidId(String id) { return validId(id); }

    /** Ignore malformed historical entries without discarding the saved history. */
    public static List<String> ids(Context c) {
        Map<String, ?> saved;
        try {
            saved = prefs(c).getAll();
        } catch (RuntimeException error) {
            Log.w("TweakRecentPdf", "Could not read PDF history", error);
            return new ArrayList<>();
        }
        if (saved == null) {
            Log.w("TweakRecentPdf", "PDF history preferences returned no data");
            return new ArrayList<>();
        }
        // An identifier may appear in both the normal and recovery sets after
        // a legacy preference repair. Display it once, keeping its timestamp.
        Set<String> uniqueIds = new LinkedHashSet<>();
        // Keep new opens visible even if an older install stored "recent" with
        // an incompatible type. The original value is left untouched.
        Object recent = saved.get("recent");
        Object recovered = saved.get("recent_recovery");
        // A damaged or concurrently modified legacy set can throw while being
        // traversed. Keep any valid entries already collected rather than crash
        // the Recent PDFs screen or rewrite the stored preferences.
        for (Object source : new Object[]{recent, recovered}) {
            if (!(source instanceof Set<?>)) continue;
            try {
                for (Object value : (Set<?>) source) {
                    if (!(value instanceof String)) continue;
                    String id = (String) value;
                    if (validId(id)) uniqueIds.add(id);
                }
            } catch (RuntimeException error) {
                Log.w("TweakRecentPdf", "Skipping unreadable PDF history entries", error);
            }
        }
        List<String> ids = new ArrayList<>(uniqueIds);
        // Sort from a single preferences snapshot: avoid repeated disk-backed lookups
        // for each comparator invocation when a large PDF library is opened.
        ids.sort((a, b) -> {
            long ta = timestamp(saved.get("recent:" + a));
            long tb = timestamp(saved.get("recent:" + b));
            int order = Long.compare(tb, ta);
            return order != 0 ? order : a.compareTo(b);
        });
        return ids;
    }

    private static long timestamp(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    public static long time(Context c, String id) {
        if (!validId(id)) return 0L;
        try {
            Map<String, ?> snapshot = prefs(c).getAll();
            return snapshot == null ? 0L : timestamp(snapshot.get("recent:" + id));
        } catch (RuntimeException error) {
            return 0L;
        }
    }

    public static String name(Context c, String id) {
        if (!validId(id)) return "PDF";
        try {
            Map<String, ?> snapshot = prefs(c).getAll();
            if (snapshot == null) return "PDF";
            Object value = snapshot.get("recent_name:" + id);
            String stored = value instanceof String ? safeDisplayName((String) value) : null;
            if (stored != null) return stored;
            String part = safeDisplayName(Uri.parse(id).getLastPathSegment());
            return part == null ? "PDF" : part;
        } catch (RuntimeException error) {
            Log.w("TweakRecentPdf", "Could not read PDF display name", error);
            return "PDF";
        }
    }

    // Serialize in-process history updates so concurrent PDF opens and rename callbacks
    // cannot both read the same old set and overwrite one another's additions.
    public static synchronized void record(Context c, String id, String name) {
        if (!validId(id)) return;
        try {
            SharedPreferences p = prefs(c);
            // Read the stored set directly. ids(c) intentionally returns an empty
            // list on read errors; using that fallback here could silently replace
            // the user's entire Recent PDFs history after a transient failure.
            Map<String, ?> snapshot = p.getAll();
            if (snapshot == null) {
                Log.w("TweakRecentPdf", "Could not record PDF history: preference snapshot unavailable");
                return;
            }
            Object raw = snapshot.get("recent");
            // An incompatible preference type must not prevent newly opened PDFs
            // from appearing, or be overwritten while attempting recovery.
            boolean recover = raw != null && !(raw instanceof Set<?>);
            if (raw instanceof Set<?>) {
                // A legacy mixed-type set cannot safely be rewritten as StringSet.
                // Preserve it verbatim and record new opens in the recovery set.
                for (Object entry : (Set<?>) raw) {
                    if (!(entry instanceof String)) {
                        recover = true;
                        break;
                    }
                }
            }
            // Keep updating an identifier in the set that already owns it.
            // A repaired normal set can coexist with older recovery entries;
            // writing the same URI to both sets would create stale duplicates
            // and complicate subsequent rename and deletion callbacks.
            Object recoveryValue = snapshot.get("recent_recovery");
            if (!recover && (raw == null || (raw instanceof Set<?> && !((Set<?>) raw).contains(id)))
                    && recoveryValue instanceof Set<?> && ((Set<?>) recoveryValue).contains(id)) {
                recover = true;
            }
            String key = recover ? "recent_recovery" : "recent";
            // The recovery preference can itself have an incompatible legacy
            // type. Never overwrite either malformed value just to record an open.
            Object storedValue = snapshot.get(key);
            if (storedValue != null && !(storedValue instanceof Set<?>)) {
                Log.w("TweakRecentPdf", "History set has an incompatible type: " + key);
                return;
            }
            // Preserve historical entries verbatim on writes. ids() filters invalid
            // identifiers for display, but recording a new PDF must not erase
            // older entries that may be recoverable after a provider change.
            Set<String> ids = new HashSet<>();
            if (storedValue instanceof Set<?>) {
                for (Object entry : (Set<?>) storedValue) {
                    if (!(entry instanceof String)) {
                        // Do not silently discard an unrecognized historical entry.
                        Log.w("TweakRecentPdf", "History contains a non-string entry");
                        return;
                    }
                    ids.add((String) entry);
                }
            }
            ids.add(id);
            // Provider display names are untrusted metadata; bound and normalize
            // them before they reach preferences or a TextView.
            String displayName = safeDisplayName(name);
            // A caller may know the URI before its display name has loaded. Do not
            // erase an earlier useful title when that asynchronous lookup is empty.
            SharedPreferences.Editor edit = p.edit().putStringSet(key, ids)
                .putLong("recent:" + id, System.currentTimeMillis());
            if (displayName != null) {
                edit.putString("recent_name:" + id, displayName);
            }
            edit.apply();
        } catch (RuntimeException error) {
            // History is optional: a failed preferences write must not interrupt
            // opening a PDF or crash the reader on a damaged storage state.
            Log.w("TweakRecentPdf", "Could not record PDF history", error);
        }
    }

    /** Remove only this document from a well-formed history set. Never delete the file. */
    static synchronized void forget(Context c, String id) {
        if (!validId(id)) return;
        try {
            SharedPreferences p = prefs(c);
            Map<String, ?> snapshot = p.getAll();
            if (snapshot == null) {
                Log.w("TweakRecentPdf", "Could not remove history item: preference snapshot unavailable");
                return;
            }
            SharedPreferences.Editor edit = p.edit();
            for (String key : new String[]{"recent", "recent_recovery"}) {
                Object raw = snapshot.get(key);
                if (!(raw instanceof Set<?>) || !((Set<?>) raw).contains(id)) continue;
                Set<String> kept = new HashSet<>();
                for (Object value : (Set<?>) raw) {
                    if (!(value instanceof String)) return;
                    if (!id.equals(value)) kept.add((String) value);
                }
                edit.putStringSet(key, kept);
            }
            edit.remove("recent:" + id).remove("recent_name:" + id).apply();
        } catch (RuntimeException error) {
            Log.w("TweakRecentPdf", "Could not remove history item", error);
        }
    }

    public static synchronized void rename(Context c, String oldId, String newId, String name) {
        if (!validId(oldId) || !validId(newId)) return;
        try {
            SharedPreferences p = prefs(c);
        String displayName = safeDisplayName(name);
        // Read the stored set directly: ids(c) returns an empty list on a
        // preferences read failure, which must never become a destructive write.
        Map<String, ?> snapshot = p.getAll();
        if (snapshot == null) {
            Log.w("TweakRecentPdf", "Could not rename history: preference snapshot unavailable");
            return;
        }
        Object raw = snapshot.get("recent");
        Object recoveryValue = snapshot.get("recent_recovery");
        // Select the set containing the source before validating its contents.
        // A damaged or absent normal set must not block renaming an independently
        // saved recovery entry, and neither set may be silently rewritten.
        boolean recover = raw != null && !(raw instanceof Set<?>);
        if (!recover && (raw == null || (raw instanceof Set<?> && !((Set<?>) raw).contains(oldId)))
                && recoveryValue instanceof Set<?> && ((Set<?>) recoveryValue).contains(oldId)) {
            recover = true;
        }
        String key = recover ? "recent_recovery" : "recent";
        // Read from the same snapshot used to choose the history key. A
        // malformed recovery preference must not be replaced by an empty set,
        // and a mixed-type set must not lose entries during a rename.
        Object storedValue = snapshot.get(key);
        if (storedValue != null && !(storedValue instanceof Set<?>)) {
            Log.w("TweakRecentPdf", "Cannot rename malformed history set: " + key);
            return;
        }
        Set<String> ids = new HashSet<>();
        if (storedValue instanceof Set<?>) {
            for (Object entry : (Set<?>) storedValue) {
                if (!(entry instanceof String)) {
                    Log.w("TweakRecentPdf", "Cannot rename history with non-string entries");
                    return;
                }
                ids.add((String) entry);
            }
        }
        // Recovery entries may outlive a repaired normal preference. Rename the
        // set actually containing the source rather than silently ignoring it.
        Set<?> recoveryIds = recoveryValue instanceof Set<?> ? (Set<?>) recoveryValue
            : Collections.emptySet();
        // A metadata-only rename can keep the same URI. Removing and re-adding
        // the same preference keys would otherwise erase its existing title.
        if (oldId.equals(newId)) {
            // Ignore late metadata callbacks after this PDF was removed from history.
            if (!ids.contains(oldId)) return;
            if (displayName != null) {
                p.edit().putString("recent_name:" + oldId, displayName).apply();
            }
            return;
        }
        // Ignore stale callbacks for documents that are no longer in history.
        // In particular, do not overwrite an existing destination entry with
        // metadata from an unrelated or previously removed source document.
        if (!ids.contains(oldId)) return;
        // A stale rename callback must not overwrite an independently tracked
        // destination PDF or its reading position and display name.
        // A destination recorded in either history set must not be replaced.
        Object normalValue = snapshot.get("recent");
        if (ids.contains(newId)
            || (normalValue instanceof Set<?> && ((Set<?>) normalValue).contains(newId))
            || recoveryIds.contains(newId)) return;
        // The same URI can exist in both history sets after legacy recovery.
        // Move it out of both sets atomically so a stale duplicate does not
        // reappear with missing metadata after the rename.
        Set<String> recoveredAfterRename = null;
        Set<String> normalAfterRename = null;
        if (!recover && recoveryIds.contains(oldId)) {
            recoveredAfterRename = new HashSet<>();
            for (Object entry : recoveryIds) {
                if (!(entry instanceof String)) {
                    Log.w("TweakRecentPdf", "Cannot rename mixed-type recovery history");
                    return;
                }
                recoveredAfterRename.add((String) entry);
            }
            recoveredAfterRename.remove(oldId);
        }
        // If recovery owns the source, an older normal-set duplicate must also
        // disappear. Validate the entire set before rewriting it, preserving
        // malformed legacy data rather than dropping unknown entries.
        if (recover && normalValue instanceof Set<?> && ((Set<?>) normalValue).contains(oldId)) {
            normalAfterRename = new HashSet<>();
            for (Object entry : (Set<?>) normalValue) {
                if (!(entry instanceof String)) {
                    Log.w("TweakRecentPdf", "Cannot rename mixed-type normal history");
                    return;
                }
                normalAfterRename.add((String) entry);
            }
            normalAfterRename.remove(oldId);
        }
        ids.remove(oldId);
        ids.add(newId);
        // Use the same snapshot that selected the source and checked destination
        // collisions. A second read can observe a different state between checks,
        // making a stale rename overwrite newer history metadata.
        Map<String, ?> metadata = snapshot;
        long last = Math.max(timestamp(metadata.get("recent:" + oldId)),
            timestamp(metadata.get("recent:" + newId)));
        // Preserve a known display name if a file move/rename callback supplies
        // no title. Never discard the newer URI's existing name unnecessarily.
        if (displayName == null) {
            Object current = metadata.get("recent_name:" + newId);
            String savedName = current instanceof String
                ? safeDisplayName((String) current) : null;
            if (savedName == null) {
                current = metadata.get("recent_name:" + oldId);
                savedName = current instanceof String
                    ? safeDisplayName((String) current) : null;
            }
            displayName = savedName;
        }
        SharedPreferences.Editor edit = p.edit().remove("recent_name:" + oldId)
            .remove("recent:" + oldId).putStringSet(key, ids)
            .putLong("recent:" + newId, last);
        if (displayName != null) {
            edit.putString("recent_name:" + newId, displayName);
        }
        if (recoveredAfterRename != null) {
            edit.putStringSet("recent_recovery", recoveredAfterRename);
        }
        if (normalAfterRename != null) {
            edit.putStringSet("recent", normalAfterRename);
        }
        edit.apply();
        } catch (RuntimeException error) {
            // History metadata is optional; a failed rename must not interrupt
            // the underlying document operation or crash the file manager.
            Log.w("TweakRecentPdf", "Could not rename PDF history", error);
        }
    }
}
