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
        // Generated palette resources must stay aligned: otherwise a colour can
        // select the wrong launcher alias or an absent icon on some builds.
        int expected = SECTORS * RINGS;
        if (names.length != expected || colours.length != expected) {
            throw new IllegalStateException("Named palette size mismatch: names="
                    + names.length + ", colours=" + colours.length + ", expected=" + expected);
        }
        // A missing label makes a shade impossible to identify in Settings.
        // Validate names before exposing the picker, rather than rendering blank rows.
        java.util.HashSet<String> seenNames = new java.util.HashSet<>();
        java.util.HashSet<Integer> seenColours = new java.util.HashSet<>();
        for (int i = 0; i < expected; i++) {
            String name = names[i];
            if (name == null || name.trim().isEmpty()) {
                throw new IllegalStateException("Missing palette name at " + i);
            }
            // Match the generator's case-insensitive uniqueness contract.
            if (!seenNames.add(name.trim().toLowerCase(java.util.Locale.ROOT))) {
                throw new IllegalStateException("Duplicate palette name at " + i + ": " + name);
            }
            // Launcher aliases encode RGB, not alpha. Reject translucent shades
            // and RGB collisions before exposing aliases that cannot be unique.
            int argb = colours[i];
            if ((argb >>> 24) != 0xFF) {
                throw new IllegalStateException("Non-opaque palette colour at " + i);
            }
            if (!seenColours.add(argb & 0x00FFFFFF)) {
                throw new IllegalStateException("Duplicate palette RGB colour at " + i);
            }
        }
        icons = new int[expected];
        TypedArray ids = res.obtainTypedArray(R.array.wheel_icons);
        try {
            if (ids.length() != expected) {
                throw new IllegalStateException("Named palette icon count=" + ids.length()
                        + ", expected=" + expected);
            }
            for (int i = 0; i < icons.length; i++) {
                icons[i] = ids.getResourceId(i, 0);
                if (icons[i] == 0) throw new IllegalStateException("Missing palette icon at " + i);
            }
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
