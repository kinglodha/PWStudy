package com.study.pwjarvis;

import java.util.*;
import java.util.regex.*;
import com.study.pwjarvis.PdfIndex.Item;

/** Query and ordering rules shared by scans, recent files and saved folders. */
final class PdfCatalog {
    static final String[] LAYOUTS = {"List","Condensed","Grid","Book Cover"};
    static final String[] SUBJECTS = {"All","Biology","Chemistry","Physics","Download"};
    static final String[] ORDERS = {"Name","Date added","Last opened","File size","Page count","Modified"};
    static final String[] FILTERS = {"All files","Unread","In progress","Completed","Large files","Recently added","Unfinished","Annotated"};
    static final String[] TAGS = {"Theory","Questions","Short Notes","PYQ"};
    static final int DAY = 86400000;
    private static final Pattern SIZE = Pattern.compile(
            "(?:size\\s*:?\\s*)?([<>]=?|=)?\\s*(\\d+(?:\\.\\d+)?)\\s*([kmgt]?)(i?)b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOWNLOAD = Pattern.compile("(^|/)downloads?(/|$)",Pattern.CASE_INSENSITIVE);

    static final class Row {
        final Item file;
        final String path, subject, tag;
        final int tagColor, progress, pages;
        final long added, opened;
        final boolean done, pinned, favorite, selected, fresh;
        Row(Item file, String path, String subject, String tag, int color,
            int progress, int pages, long added, long opened, boolean done, boolean pinned,
            boolean favorite, boolean selected, boolean fresh) {
            this.file=file; this.path=path; this.subject=subject; this.tag=tag; tagColor=color;
            this.progress=progress; this.pages=pages; this.added=added; this.opened=opened;
            this.done=done; this.pinned=pinned; this.favorite=favorite; this.selected=selected;
            this.fresh=fresh;
        }
        boolean same(Row other) {
            return file.name.equals(other.file.name) && file.modified==other.file.modified
                    && file.size==other.file.size && file.directory==other.file.directory
                    && path.equals(other.path) && tag.equals(other.tag) && tagColor==other.tagColor
                    && progress==other.progress && pages==other.pages && done==other.done
                    && pinned==other.pinned && favorite==other.favorite && selected==other.selected
                    && fresh==other.fresh && opened==other.opened;
        }
        boolean matchesState(String filter, boolean hideRead) {
            if (filter.equals("Completed")) return done;
            if (done && hideRead) return false;
            if (filter.equals("Large files")) return file.size>50L*1024*1024;
            if (filter.equals("Recently added")) return fresh;
            if (filter.equals("Unfinished")) return !done && progress<100;
            if (filter.equals("Unread")) return !done && progress==0;
            if (filter.equals("In progress")) return !done && progress>0;
            return true;
        }
        boolean in(String category) {
            return category.equals("All") || subject.equals(category)
                    || (category.equals("Download") && DOWNLOAD.matcher(path).find());
        }
    }

    static final class Query {
        final String term;
        private String op;
        private double bytes, tolerance;
        Query(String input) {
            term = normalize(input);
            Matcher m = SIZE.matcher(term);
            if (m.matches()) {
                String number=m.group(2);
                op=m.group(1)==null ? "~" : m.group(1);
                double unit=Math.pow(m.group(4).isEmpty()?1000:1024, " kmgt".indexOf(m.group(3).isEmpty()?" ":m.group(3)));
                bytes=Double.parseDouble(number)*unit;
                int decimals=number.indexOf('.')<0 ? 0 : number.length()-number.indexOf('.')-1;
                tolerance=unit/(2*Math.pow(10,decimals));
            }
        }
        boolean matches(Row row, Set<String> indexed) {
            if (term.isEmpty()) return true;
            if (op!=null) {
                long size=row.file.size;
                if (row.file.directory || size<0) return false;
                switch(op) {
                    case ">": return size>bytes;
                    case ">=": return size>=bytes;
                    case "<": return size<bytes;
                    case "<=": return size<=bytes;
                    case "=": return size==bytes;
                    default: return Math.abs(size-bytes)<tolerance || size==bytes;
                }
            }
            return normalize(row.file.name+" "+row.path+" "+row.subject+" "+row.tag).contains(term)
                    || indexed.contains(row.file.id);
        }
    }
    static String normalize(String label) {
        return label.trim().toLowerCase(Locale.ROOT).replace('_',' ').replace('-',' ');
    }
    static String suggestedTag(String name) {
        String value=normalize(name);
        if (value.contains("pyq") || value.contains("previous year")) return TAGS[3];
        if (value.contains("short notes") || value.contains("revision")) return TAGS[2];
        if (value.contains("question") || value.contains("practice") || value.contains("mcq")) return TAGS[1];
        if (value.contains("theory")) return TAGS[0];
        return "";
    }
    static String layout(String stored) {
        return Arrays.asList(LAYOUTS).contains(stored) ? stored : LAYOUTS[0];
    }
    static int columns(String layout, int desired, int width) {
        if (!layout.equals("Grid") && !layout.equals("Book Cover")) return 1;
        int automatic = width>=720 ? 4 : width>=520 || layout.equals("Book Cover") ? 3 : 2;
        int count = desired>=2 && desired<=4 ? desired : automatic;
        return Math.max(1, Math.min(count, width/80));
    }
    static Comparator<Row> comparator(String order, boolean ascending) {
        return (a,b)->{
            if(a.pinned!=b.pinned) return a.pinned?-1:1;
            if(a.file.directory!=b.file.directory) return a.file.directory?-1:1;
            int value;
            switch(order) {
                case "Date added": value=Long.compare(a.added,b.added); break;
                case "Last opened": value=Long.compare(a.opened,b.opened); break;
                case "File size": value=Long.compare(a.file.size,b.file.size); break;
                case "Page count":
                    if ((a.pages>0)!=(b.pages>0)) return a.pages>0?-1:1;
                    value=Integer.compare(a.pages,b.pages); break;
                case "Modified": value=Long.compare(a.file.modified,b.file.modified); break;
                default: value=a.file.name.compareToIgnoreCase(b.file.name);
            }
            if(value!=0) return ascending?value:-value;
            int name=a.file.name.compareToIgnoreCase(b.file.name);
            return name==0 ? a.file.id.compareTo(b.file.id) : name;
        };
    }
    static String path(PdfIndex index, Item file) {
        if (file.parent==null) {
            if (file.id.startsWith("/")) return file.id.substring(0,file.id.lastIndexOf('/'));
            return "";
        }
        if (file.parent.startsWith("/") || index==null) return file.parent;
        Deque<String> names=new ArrayDeque<>();
        for (Item p=index.items.get(file.parent);p!=null;p=index.items.get(p.parent)) names.addFirst(p.name);
        StringBuilder display=new StringBuilder();
        for(String name:names) { if(display.length()>0) display.append('/'); display.append(name); }
        return display.toString();
    }
    static String version(Item item) { return item.modified+":"+item.size+":"+item.id; }
    static boolean downloadRoot(String path) {
        int sep=path.lastIndexOf('/');
        String name=path.substring(sep+1);
        return "Download".equalsIgnoreCase(name) || "Downloads".equalsIgnoreCase(name);
    }
}
