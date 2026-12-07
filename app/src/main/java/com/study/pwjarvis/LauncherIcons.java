package com.study.pwjarvis;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import java.util.ArrayList;
import java.util.List;

final class LauncherIcons {
    private LauncherIcons() {}
    private static final String PREFIX = "com.study.pwjarvis.Tweak";
    static final String ORIGINAL = PREFIX + "DefaultLauncher";
    static final String MINIMAL = PREFIX + "InfinityLauncher";
    private static final String COLOURED = PREFIX + "Colour";

    static String named(int colour) { return COLOURED + AdvancedColours.toHex(colour, false).substring(1); }

    static int shadeIndex(String alias, NamedPalette palette) {
        if (!alias.startsWith(COLOURED)) return -1;
        for (int i = 0; i < palette.colours.length; i++) if (named(palette.colours[i]).equals(alias)) return i;
        return -1;
    }

    private static List<ComponentName> enabled(Context context) {
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.getPackageName());
        ArrayList<ComponentName> result = new ArrayList<>();
        for (ResolveInfo info : context.getPackageManager().queryIntentActivities(query, 0)) {
            String name = info.activityInfo.name;
            if (name.equals(ORIGINAL) || name.equals(MINIMAL) || name.startsWith(COLOURED)) {
                result.add(new ComponentName(context, name));
            }
        }
        return result;
    }

    static String current(Context context) {
        List<ComponentName> active = enabled(context);
        return active.isEmpty() ? ORIGINAL : active.get(0).getClassName();
    }

    static void select(Context context, String alias) {
        // Reject unknown aliases before touching the active launcher component.
        if (alias == null || !(ORIGINAL.equals(alias) || MINIMAL.equals(alias)
                || shadeIndex(alias, new NamedPalette(context)) >= 0)) {
            throw new IllegalArgumentException("Unknown launcher icon alias");
        }
        PackageManager pm = context.getPackageManager();
        ComponentName target = new ComponentName(context, alias);
        try {
            // The target can be disabled by default and absent from launcher queries.
            pm.getActivityInfo(target, PackageManager.MATCH_DISABLED_COMPONENTS);
        } catch (PackageManager.NameNotFoundException error) {
            throw new IllegalArgumentException("Launcher icon alias is not declared", error);
        }
        List<ComponentName> previous = enabled(context);
        boolean alreadyEnabled = previous.remove(target);
        if (alreadyEnabled && previous.isEmpty()) return;
        int on = PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        int off = PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        int flags = PackageManager.DONT_KILL_APP;
        if (Build.VERSION.SDK_INT >= 33) {
            ArrayList<PackageManager.ComponentEnabledSetting> changes = new ArrayList<>();
            if (!alreadyEnabled) changes.add(new PackageManager.ComponentEnabledSetting(target, on, flags));
            for (ComponentName old : previous) changes.add(new PackageManager.ComponentEnabledSetting(old, off, flags));
            pm.setComponentEnabledSettings(changes);
        } else {
            // Keep a launchable entry even if the settings screen is interrupted mid-switch.
            if (!alreadyEnabled) pm.setComponentEnabledSetting(target, on, flags);
            for (ComponentName old : previous) pm.setComponentEnabledSetting(old, off, flags);
        }
        // Launcher queries can lag behind PackageManager component changes on
        // Android 13–15 while the home launcher refreshes its icon cache.
        // Verify the authoritative component overrides instead of treating a
        // stale launcher query as a failed icon switch.
        if (pm.getComponentEnabledSetting(target) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            throw new IllegalStateException("Launcher component was not enabled: " + target);
        }
        for (ComponentName old : previous) {
            if (pm.getComponentEnabledSetting(old) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                throw new IllegalStateException("Previous launcher component remains enabled: " + old);
            }
        }
    }
}
