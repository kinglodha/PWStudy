package com.study.pwjarvis;

import java.nio.file.*;
import java.io.IOException;
import java.util.*;

/** Standalone JVM test using only disposable files. No Android storage permission needed. */
public final class PdfIndexRegression {
    private static final class Observer implements PdfIndex.Listener {
        PdfIndex first;
        boolean stop;
        public boolean cancelled() { return stop; }
        public void partial(PdfIndex snapshot) { if (first == null) first = snapshot; }
    }

    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
    }

    private static void touch(Path base, String name) throws IOException {
        Path file = base.resolve(name);
        Files.createDirectories(file.getParent());
        Files.createFile(file);
    }

    private static void exercise(Path base) throws Exception {
        String root = base.toString();
        for (int n = 0; n < 460; n++) touch(base, "Download/" + n + ".pdf");
        for (String name : Arrays.asList(
                "Chemistry/Unit1.PDF", "Chemistry/Redox/Questions.pdf", "Biology/Cell.pdf",
                "Chemistry2/Unit1.pdf", "Documents/Chemistry/Unit1.pdf",
                "Android/media/org.telegram.messenger/Telegram/Telegram Documents/Bio.pdf", "root.pdf",
                "Download/not.pdf.png", "cache/stale.pdf", "Android/data/sample/private.pdf", "Android/obb/blocked.pdf",
                "com.pdfmergetool.merge/output.pdf", ".hidden/secret.pdf", "Download/.private.pdf",
                "Empty/sub/notes.txt", "DCIM/camera.jpg")) touch(base, name);
        Files.createSymbolicLink(base.resolve("Loop"), base);
        Files.createSymbolicLink(base.resolve("Copy.pdf"), base.resolve("root.pdf"));
        Observer observer = new Observer();
        PdfIndex index = PdfIndex.local(base.toFile(), false, false, Collections.emptySet(), observer);
        check(index.fileCount == 467 && !index.incomplete, "expected exactly 467 PDFs");
        check(index.visitedFolders == index.folderCount, "every discovered folder counted once");
        check(observer.first.visitedFolders <= observer.first.folderCount, "early counts are bounded");
        check(observer.first != null && observer.first.fileCount > 0 && observer.first.fileCount < index.fileCount,
                "early results should be independent of the final scan");
        check(!index.automaticFolders.containsKey(root + "/Android")
                && !index.automaticFolders.containsKey(root + "/Documents")
                && !index.automaticFolders.containsKey(root + "/Empty"), "no empty/ancestor shortcuts");
        check(index.automaticFolders.size() == 7, "direct folders only, retain same names at distinct paths");
        check(index.covers.containsKey(root + "/Documents"), "ancestor has a preview in folder mode");
        check(index.contents(root + "/Chemistry").size() == 2, "nested PDFs without sibling prefix collisions");
        PdfSelection selected = new PdfSelection();
        selected.toggle(index.contents(root + "/Chemistry"));
        selected.toggle(index.contents(root + "/Biology"));
        check(selected.size() == 3 && selected.files().get(2).name.equals("Cell.pdf"), "order across folders");
        List<PdfIndex.Item> order = selected.files();
        order.addAll(index.contents(root + "/Chemistry/Redox"));
        order.add(index.items.get(root + "/Chemistry"));
        selected.replace(order);
        check(selected.size() == 3 && selected.active, "overlapping roots add a file once, never a directory");
        selected.toggle(index.contents(root + "/Chemistry/Redox"));
        check(selected.size() == 2, "deselect a nested PDF");
        order = selected.files();
        Collections.reverse(order);
        selected.replace(order);
        check(selected.files().get(0).name.equals("Cell.pdf"), "manual merge order retained");
        selected.clear();
        check(!selected.active && selected.size() == 0, "cancel returns to read mode");
        PdfIndex hidden = PdfIndex.local(base.toFile(), false, false, Collections.singleton(root + "/Chemistry"), new Observer());
        check(hidden.fileCount == 465 && hidden.items.containsKey(root + "/Chemistry2/Unit1.pdf"),
                "exclusion is limited to one subtree");
        check(Files.exists(base.resolve("Chemistry/Redox/Questions.pdf")), "hiding never removes source files");
        PdfIndex expanded = PdfIndex.local(base.toFile(), true, true, Collections.emptySet(), new Observer());
        check(expanded.fileCount == 471 && !expanded.items.containsKey(root + "/Android/data"),
                "restore app/hidden folders without exposing protected directories");
        Observer stopped = new Observer();
        stopped.stop = true;
        check(PdfIndex.local(base.toFile(), false, false, Collections.emptySet(), stopped).fileCount == 0,
                "cancelled scans stop before enumeration");
        System.out.println("PASS: 467 PDFs, early results, filtering, symlinks, exclusions, folder overlap, selection order, cancellation");
    }

    public static void main(String[] args) throws Exception {
        Path base = Files.createTempDirectory("tweak-index-").toRealPath();
        try { exercise(base); }
        finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(base)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try { Files.delete(path); } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
                });
            }
        }
    }
}
