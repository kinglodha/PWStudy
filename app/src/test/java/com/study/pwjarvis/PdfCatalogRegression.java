package com.study.pwjarvis;

import com.study.pwjarvis.PdfCatalog.Row;
import com.study.pwjarvis.PdfIndex.Item;
import java.util.*;

public final class PdfCatalogRegression {
    private static int checks;
    private static void check(boolean result,String label) {
        if(!result) throw new AssertionError(label);
        checks++;
    }
    private static Row row(String id,String name,long bytes,boolean pinned,int progress,int pages,boolean read) {
        Item file=new Item(id,name,"/Download/NEET",false,bytes,20);
        return new Row(file,file.parent,PdfNameRules.subject(name,file.parent),PdfCatalog.suggestedTag(name),
                1,progress,pages,10,30,read,pinned,false,false,false);
    }
    private static boolean matches(String q,Row r) {
        return new PdfCatalog.Query(q).matches(r,Collections.emptySet());
    }
    public static void main(String[] args) {
        Row questions=row("a","Redox_2_Questions_and_Solutions.pdf",24500000,false,25,48,false);
        Row notes=row("b","Living_World_01_Clean_Black.pdf",4096,true,0,0,false);
        Row done=row("c","Periodicity_Theory.pdf",1201,false,73,280,true);
        Row last=row("d","Physics_PYQ.pdf",42,false,100,1,false);
        check(questions.in("Chemistry")&&done.in("Chemistry"),"subject");
        check(notes.in("Biology")&&!notes.in("Chemistry"),"underscore words");
        check(questions.in("Download")&&questions.in("All"),"download path");
        check(questions.tag.equals("Questions")&&last.tag.equals("PYQ"),"inferred tags");
        check(matches("living world",notes)&&matches("WORLD",notes),"normalized text");
        check(matches("neet",notes)&&matches("biology",notes),"folder and subject");
        check(matches("size: >20MB",questions)&&!matches(">25MB",questions),"byte comparisons");
        check(matches("4KiB",notes)&&matches("=4096b",notes)&&!matches("<4KiB",notes),"binary unit");
        check(matches("24.5 MB",questions),"fractional unit");
        check(!matches("=0 MB",row("e","Empty.pdf",-1,false,0,-1,false)),"unknown size");
        check(notes.matchesState("Unread",false)&&questions.matchesState("In progress",true),"progress");
        check(!done.matchesState("All files",true)&&done.matchesState("Completed",true),"completion override");
        check(last.matchesState("In progress",true)&&!last.matchesState("Completed",false),"last page is not proof of reading");
        for(String order:PdfCatalog.ORDERS) for(boolean up:new boolean[]{true,false}) {
            List<Row> values=new ArrayList<>(Arrays.asList(last,questions,done,notes));
            Collections.sort(values,PdfCatalog.comparator(order,up));
            check(values.get(0)==notes,"pin survives sort "+order);
        }
        check(PdfCatalog.comparator("File size",false).compare(questions,done)<0,"largest");
        check(PdfCatalog.comparator("Page count",true).compare(done,questions)>0,"page count");
        check(!questions.same(done)&&questions.same(questions),"diff identity");
        check(PdfCatalog.columns("Book Cover",0,360)==3,"phone covers");
        check(PdfCatalog.columns("Grid",0,800)==4,"tablet");
        check(PdfCatalog.columns("List",4,800)==1,"list");
        check(PdfCatalog.columns("Grid",4,320)==4,"four columns");
        check(PdfCatalog.columns("Grid",4,280)==3,"small window");
        check(PdfCatalog.layout("removed").equals("List"),"invalid preference");
        PdfIndex index=new PdfIndex("content://base","Study");
        index.add(new Item("child","Chemistry",index.root,true,0,0));
        Item file=new Item("abc","Notes.pdf","child",false,100,12);
        index.add(file);
        check(PdfCatalog.path(index,file).equals("Study/Chemistry"),"provider breadcrumb");
        PdfSelection selected=new PdfSelection();
        selected.range(Arrays.asList(notes.file,questions.file,done.file,questions.file),false);
        selected.range(Arrays.asList(done.file,last.file),true);
        check(selected.size()==2 && selected.files().get(0)==notes.file,"drag selection is idempotent and ordered");
        check(PdfCatalog.downloadRoot("/storage/Download")&&!PdfCatalog.downloadRoot("/Download/Chemistry"),"organizer scope");
        System.out.println("PASS: "+checks+" catalog, search, responsive layout and drag-selection assertions");
    }
}
