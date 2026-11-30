package com.study.pwjarvis;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;

/** Warren Mars's wheel, clockwise from red, with each sector ordered centre to rim. */
final class NamedPalette {
    static final int SECTORS = AdvancedColours.HUE_SECTORS;
    static final int RINGS = AdvancedColours.SHADE_RINGS;
    final String[] names;
    final int[] colours;
    final int[] icons;

    NamedPalette(Context context) {
        Resources res = context.getResources();
        names = res.getStringArray(R.array.wheel_names);
        colours = res.getIntArray(R.array.wheel_argb);
        icons = new int[names.length];
        TypedArray ids = res.obtainTypedArray(R.array.wheel_icons);
        try {
            for (int i = 0; i < icons.length; i++) icons[i] = ids.getResourceId(i, 0);
        } finally { ids.recycle(); }
    }

    int indexOf(int colour) {
        for (int i = 0; i < colours.length; i++) if (colours[i] == colour) return i;
        return -1;
    }

    String describe(int colour) {
        int index = indexOf(colour);
        return index >= 0 ? names[index] : AdvancedColours.toHex(colour, false);
    }
}
