package com.study.pwjarvis;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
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
        // Launcher queries are cached by some home apps and may omit aliases
        // that were just enabled. Inspect our declared aliases directly.
        PackageManager pm = context.getPackageManager();
        ArrayList<ComponentName> result = new ArrayList<>();
        ArrayList<String> aliases = new ArrayList<>();
        aliases.add(ORIGINAL);
        aliases.add(MINIMAL);
        NamedPalette palette = new NamedPalette(context);
        for (int colour : palette.colours) aliases.add(named(colour));
        for (String alias : aliases) {
            ComponentName component = new ComponentName(context, alias);
            int state = pm.getComponentEnabledSetting(component);
            // The original launcher is enabled in the manifest; all optional
            // aliases are disabled by default until explicitly selected.
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    || (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                        && ORIGINAL.equals(alias))) {
                result.add(component);
            }
        }
        return result;
    }

    static String current(Context context) {
        List<ComponentName> active = enabled(context);
        if (active.isEmpty()) return ORIGINAL;
        // A launcher alias may remain manifest-enabled while another alias has
        // been explicitly enabled (for example after an interrupted upgrade).
        // Prefer an explicit component override over the manifest default so
        // Settings shows the icon actually selected by the user.
        PackageManager pm = context.getPackageManager();
        String explicitOriginal = null;
        for (ComponentName component : active) {
            if (pm.getComponentEnabledSetting(component)
                    != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) continue;
            // If an interrupted switch left multiple aliases explicitly enabled,
            // prefer a selected alternate over the original manifest alias.
            // The next successful select() will disable the remaining aliases.
            if (!ORIGINAL.equals(component.getClassName())) return component.getClassName();
            explicitOriginal = component.getClassName();
        }
        return explicitOriginal != null ? explicitOriginal : active.get(0).getClassName();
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
