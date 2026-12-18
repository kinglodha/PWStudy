package com.study.pwjarvis;

import java.util.*;

/** Tap order is merge order. Expanding overlapping folders never duplicates a PDF. */
final class PdfSelection {
    interface Key { String of(String id); }
    private final Key key;

    PdfSelection() { this(id -> id); }
    PdfSelection(Key key) { this.key = key; }
    private final LinkedHashMap<String, PdfIndex.Item> selected = new LinkedHashMap<>();
    boolean active;
    boolean contains(String id) { return selected.containsKey(key.of(id)); }
    int size() { return selected.size(); }
    List<PdfIndex.Item> files() { return new ArrayList<>(selected.values()); }
    void clear() { selected.clear(); active = false; }

    void toggle(List<PdfIndex.Item> files) {
        active = true;
        boolean remove = true;
        for (PdfIndex.Item file : files) {
            if (!file.directory && !contains(file.id)) { remove = false; break; }
        }
        for (PdfIndex.Item file : files) {
            if (file.directory) continue;
            String identity = key.of(file.id);
            if (remove) selected.remove(identity);
            else if (!selected.containsKey(identity)) selected.put(identity, file);
        }
    }

    void range(List<PdfIndex.Item> files, boolean remove) {
        active = true;
        for (PdfIndex.Item item : files) {
            if (item.directory) continue;
            String id = key.of(item.id);
            if (remove) selected.remove(id);
            else if (!selected.containsKey(id)) selected.put(id, item);
        }
    }

    void replace(List<PdfIndex.Item> ordered) {
        clear();
        toggle(ordered);
    }
}
