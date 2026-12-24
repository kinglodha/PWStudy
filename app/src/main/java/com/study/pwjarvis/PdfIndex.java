package com.study.pwjarvis;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

/** Worker-owned while scanning. Publish a copy for early results, then the final index. */
final class PdfIndex {
    static final int MAX_FOLDERS = 20000, MAX_FILES = 30000;
    static final class Item {
        final String id, name, parent;
        final long size, modified;
        final boolean directory;

        Item(String id, String name, String parent, boolean directory, long size, long modified) {
            this.id = id;
            this.name = name;
            this.parent = parent;
            this.directory = directory;
            this.size = size;
            this.modified = modified;
        }
    }

    interface Listener {
        boolean cancelled();
        void partial(PdfIndex snapshot);
    }

    final Map<String, Item> items = new LinkedHashMap<>();
    final Map<String, String> covers = new HashMap<>();
    final Map<String, String> automaticFolders = new LinkedHashMap<>();
    final String root;
    int fileCount, folderCount, visitedFolders;
    boolean incomplete;
    private long lastPublish;
    private int published, publishedFolders;
    private static final Pattern PACKAGE = Pattern.compile(
            "(?:com|org|net|io|in|app|cn|co|me|android)\\.[a-z0-9_]+(?:\\.[a-z0-9_]+)+",
            Pattern.CASE_INSENSITIVE);
    private static final Set<String> NOISE = new HashSet<>(Arrays.asList(
            "cache", "caches", "code_cache", "thumbnails", "lost.dir", "tmp", "temp",
            "trash", "recyclebin", "recycle bin", "$recycle.bin"));

    PdfIndex(String root, String name) {
        this.root = root;
        add(new Item(root, name, null, true, 0, 0));
    }

    private PdfIndex(PdfIndex source) {
        root = source.root;
        items.putAll(source.items);
        covers.putAll(source.covers);
        automaticFolders.putAll(source.automaticFolders);
        fileCount = source.fileCount;
        folderCount = source.folderCount;
        visitedFolders = source.visitedFolders;
        incomplete = source.incomplete;
    }

    void publishIfReady(Listener listener) {
        if (listener.cancelled() || (published == fileCount && (visitedFolders - publishedFolders < 64))) return;
        long now = System.nanoTime();
        if (published > 0 && now - lastPublish < 600_000_000L) return;
        lastPublish = now;
        published = fileCount;
        publishedFolders = visitedFolders;
        listener.partial(new PdfIndex(this));
    }

    boolean full() {
        return fileCount >= MAX_FILES || folderCount >= MAX_FOLDERS;
    }

    boolean add(Item item) {
        if (item == null || item.id == null || item.id.isEmpty() || item.name == null) return false;
        if (items.containsKey(item.id)) return false;
        items.put(item.id, item);
        if (item.directory) {
            folderCount++;
        } else {
            fileCount++;
            Item folder = items.get(item.parent);
            // Only a direct parent gets a shortcut. Ancestors still have a cover in Folder view.
            if (folder != null && !root.equals(folder.id)) automaticFolders.put(folder.id, folder.name);
            while (folder != null && !covers.containsKey(folder.id)) {
                covers.put(folder.id, item.id);
                folder = items.get(folder.parent);
            }
        }
        return true;
    }

    boolean under(Item item, String folder) {
        String parent = item.parent;
        while (parent != null) {
            if (folder.equals(parent)) return true;
            Item ancestor = items.get(parent);
            parent = ancestor == null ? null : ancestor.parent;
        }
        return false;
    }

    List<Item> contents(String folder) {
        ArrayList<Item> result = new ArrayList<>();
        for (Item item : items.values()) {
            if (!item.directory && under(item, folder)) result.add(item);
        }
        Collections.sort(result, (a, b) -> {
            int names = a.name.compareToIgnoreCase(b.name);
            return names == 0 ? a.id.compareTo(b.id) : names;
        });
        return result;
    }

    static boolean pdf(String name) {
        return name != null && name.length() >= 4
                && name.regionMatches(true, name.length() - 4, ".pdf", 0, 4);
    }

    static boolean excluded(String relative, boolean includeApps) {
        String path = relative.toLowerCase(Locale.ROOT);
        // Preserve user documents such as Telegram/WhatsApp downloads under Android/media.
        if (path.equals("android/data") || path.equals("android/obb")) return true;
        if (includeApps) return false;
        if (path.startsWith("android/") && !path.equals("android/media")
                && !path.startsWith("android/media/")) return true;
        String name = path.substring(path.lastIndexOf('/') + 1);
        return NOISE.contains(name) || (!path.startsWith("android/media/") && PACKAGE.matcher(name).matches());
    }

    static PdfIndex local(File storage, boolean showHidden, boolean includeApps,
                          Set<String> excludedFolders, Listener listener) throws IOException {
        File base = storage.getCanonicalFile();
        String prefix = base.getPath() + File.separator;
        PdfIndex index = new PdfIndex(base.getPath(), "Internal storage");
        ArrayDeque<File> queue = new ArrayDeque<>();
        queue.add(base);
        while (!queue.isEmpty() && !listener.cancelled()) {
            if (index.full()) { index.incomplete = true; break; }
            File dir = queue.removeFirst();
            index.visitedFolders++;
            File[] children;
            try {
                if (!dir.equals(dir.getCanonicalFile())) continue;
                children = dir.listFiles();
            } catch (IOException | SecurityException denied) { children = null; }
            if (children == null) { index.incomplete = true; continue; }
            for (File child : children) {
                if (listener.cancelled()) return index;
                if (index.full()) { index.incomplete = true; break; }
                String name = child.getName(), path = child.getPath();
                if ((!showHidden && name.startsWith(".")) || excludedFolders.contains(path)) continue;
                try {
                    // Avoid a canonical path lookup, Uri and DocumentFile for every photo or video.
                    boolean folder = child.isDirectory();
                    if (!folder && !pdf(name)) continue;
                    if (folder && excluded(path.substring(prefix.length()), includeApps)) continue;
                    if (!child.equals(child.getCanonicalFile())) continue;
                    if (folder) {
                        index.add(new Item(path, name, dir.getPath(), true, 0, 0));
                        if (name.equalsIgnoreCase("Download") || name.equalsIgnoreCase("Documents"))
                            queue.addFirst(child);
                        else queue.addLast(child);
                    } else if (child.isFile()) {
                        index.add(new Item(path, name, dir.getPath(), false, child.length(), child.lastModified()));
                        if (index.fileCount % 48 == 0) index.publishIfReady(listener);
                    }
                } catch (IOException | SecurityException denied) { index.incomplete = true; }
            }
            index.publishIfReady(listener);
        }
        return index;
    }
}
