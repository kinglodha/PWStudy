package com.study.pwjarvis;

import java.util.List;

public final class PdfPagePlanRegression {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) {
        List<PdfPagePlan> pages = PdfPagePlan.parse("1-10, 15, 22-30", 30);
        check(pages.size() == 20 && pages.get(10).index == 14 && pages.get(19).index == 29);
        pages = PdfPagePlan.parse("3-1 @ 270, 1@90, 5, 5", 5);
        check(pages.size() == 6 && pages.get(2).index == 0 && pages.get(1).degrees == 270
                && pages.get(3).degrees == 90 && pages.get(4).index == pages.get(5).index);
        check(PdfPagePlan.parse("2147483647", Integer.MAX_VALUE).size() == 1);
        for (String bad : new String[]{null, "", "  ", "0", "1-", "-1", "1,", "5, ,6",
                "1-2-3", "1@45", "1-101", "2147483648", "1-1000000000"}) {
            try { PdfPagePlan.parse(bad, 100); throw new AssertionError("Allowed " + bad); }
            catch (IllegalArgumentException expected) { }
        }
        try { PdfPagePlan.parse("1-20000,1", 20000); throw new AssertionError("Limit"); }
        catch (IllegalArgumentException expected) { }
        check(PdfPagePlan.requiredSpace(Long.MAX_VALUE) == Long.MAX_VALUE);
        check(PdfPagePlan.requiredSpace(-1) == 8388608L);
        System.out.println("Page ranges, output order, rotation, overflow and free space passed.");
    }
}
