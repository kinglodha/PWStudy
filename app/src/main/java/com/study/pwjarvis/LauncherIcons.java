package com.study.pwjarvis;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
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

    static void migrateLegacyLaunch(Context context, Intent intent) {
        ComponentName entry = intent == null ? null : intent.getComponent();
        if (entry == null || !context.getPackageName().equals(entry.getPackageName())
                || !entry.getClassName().startsWith(COLOURED)) return;
        try {
            // A restored task can still carry an alias the user has since disabled.
            if (isEnabled(context.getPackageManager(), entry)) select(context, ORIGINAL);
        } catch (RuntimeException error) {
            android.util.Log.w("TweakLauncher", "Could not migrate the old launcher icon", error);
        }
    }

    private static boolean isEnabled(PackageManager pm, ComponentName component) {
        int state = pm.getComponentEnabledSetting(component);
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                || (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                    && ORIGINAL.equals(component.getClassName()));
    }

    private static List<ComponentName> enabled(Context context) {
        PackageManager pm = context.getPackageManager();
        ArrayList<ComponentName> result = new ArrayList<>();
        try {
            ActivityInfo[] activities = pm.getPackageInfo(context.getPackageName(),
                    PackageManager.GET_ACTIVITIES | PackageManager.MATCH_DISABLED_COMPONENTS).activities;
            // Some OEM package managers return no activity array during package refresh.
            // Fail closed: do not switch aliases when the existing launchers are unknown.
            if (activities == null) {
                throw new IllegalStateException("Launcher activity list is unavailable");
            }
            // An empty or incomplete OEM snapshot cannot establish which launcher
            // aliases exist. Never mutate components from such a snapshot.
            if (activities.length == 0) {
                throw new IllegalStateException("Launcher activity list is empty");
            }
            int declaredLaunchers = 0;
            boolean foundOriginal = false;
            boolean foundMinimal = false;
            for (ActivityInfo activity : activities) {
                if (activity == null) continue;
                String name = activity.name;
                // Malformed OEM activity records must not abort launcher enumeration.
                if (name == null) continue;
                if (!MainActivity.class.getName().equals(activity.targetActivity)
                        || !(ORIGINAL.equals(name) || MINIMAL.equals(name) || name.startsWith(COLOURED))) continue;
                declaredLaunchers++;
                if (ORIGINAL.equals(name)) foundOriginal = true;
                if (MINIMAL.equals(name)) foundMinimal = true;
                ComponentName component = new ComponentName(context, name);
                // OEM package snapshots can repeat the same alias. A duplicate must not
                // produce duplicate component updates in the Android 13+ batch.
                if (isEnabled(pm, component) && !result.contains(component)) result.add(component);
            }
            if (declaredLaunchers == 0) {
                throw new IllegalStateException("No launcher aliases in activity list");
            }
            // A partial OEM snapshot could leave an old launcher icon enabled.
            // Require both built-in aliases before making any component changes.
            if (!foundOriginal || !foundMinimal) {
                throw new IllegalStateException("Incomplete launcher alias list");
            }
        } catch (PackageManager.NameNotFoundException error) {
            throw new IllegalStateException("Cannot read TWEAK's launcher components", error);
        }
        return result;
    }

    static String current(Context context) {
        List<ComponentName> active;
        try {
            active = enabled(context);
        } catch (RuntimeException error) {
            // OEM package managers may return an incomplete launcher snapshot.
            // Settings must remain usable; selection still fails closed in select().
            android.util.Log.w("TweakLauncher", "Could not read current launcher icon", error);
            return ORIGINAL;
        }
        if (active.isEmpty()) return ORIGINAL;
        // A launcher alias may remain manifest-enabled while another alias has
        // been explicitly enabled (for example after an interrupted upgrade).
        // Prefer an explicit component override over the manifest default so
        // Settings shows the icon actually selected by the user.
        try {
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
        } catch (RuntimeException error) {
            // Enumeration can succeed even when a later OEM component-state query fails.
            android.util.Log.w("TweakLauncher", "Could not resolve selected launcher icon", error);
            return ORIGINAL;
        }
    }

    static void select(Context context, String alias) {
        // Reject unknown aliases before touching the active launcher component.
        if (!ORIGINAL.equals(alias) && !MINIMAL.equals(alias)) {
            throw new IllegalArgumentException("Unknown launcher icon alias");
        }
        PackageManager pm = context.getPackageManager();
        ComponentName target = new ComponentName(context, alias);
        try {
            // The target can be disabled by default and absent from launcher queries.
            ActivityInfo targetInfo = pm.getActivityInfo(target, PackageManager.MATCH_DISABLED_COMPONENTS);
            if (!MainActivity.class.getName().equals(targetInfo.targetActivity)) {
                throw new IllegalArgumentException("Launcher alias does not target the main activity");
            }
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
        if (!isEnabled(pm, target)) {
            throw new IllegalStateException("Launcher component was not enabled: " + target);
        }
        for (ComponentName old : previous) {
            if (pm.getComponentEnabledSetting(old) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                throw new IllegalStateException("Previous launcher component remains enabled: " + old);
            }
        }
    }
}
