#!/usr/bin/env python3
"""Fail-closed source safeguards for TWEAK integration previews.

Run from repository root: python3 tools/check_tweak_preview.py
Static checks are not a substitute for Android compilation or device tests.
"""
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/study/pwjarvis"
MANIFEST = ROOT / "app/src/main/AndroidManifest.xml"
BUILD = ROOT / "app/build.gradle"
ANDROID = "{http://schemas.android.com/apk/res/android}"
errors = []


def require(condition, description):
    if not condition:
        errors.append(description)


def source(name):
    path = JAVA / (name + ".java")
    require(path.is_file(), "Missing source: " + name)
    return path.read_text(encoding="utf-8") if path.is_file() else ""


def check_manifest():
    tree = ET.parse(MANIFEST)
    app = tree.getroot().find("application")
    require(app is not None, "Missing application declaration")
    if app is None:
        return
    require(app.get(ANDROID + "usesCleartextTraffic") != "true",
            "Cleartext traffic must not be enabled")
    activities = app.findall("activity")
    declared = {a.get(ANDROID + "name", "").split(".")[-1] for a in activities}
    required = {
        "MainActivity", "SettingsActivity", "HomeCustomizationActivity",
        "CustomizationActivity", "PdfActivity", "PlayerActivity",
        "TelegramViewerActivity", "PdfManagerActivity", "PdfOrganizerActivity",
        "PdfStudyToolsActivity", "PdfToolbarEditorActivity",
        "DeviceDocumentsActivity", "FileManagerActivity", "LibraryActivity", "ExternalPdfActivity",
        "FocusTimerActivity", "StudyPlannerActivity", "FlashcardsActivity",
    }
    require(required <= declared, "Missing advanced activities: " + str(required - declared))
    launchers = []
    for activity in list(activities) + app.findall("activity-alias"):
        if activity.get(ANDROID + "enabled") == "false":
            continue
        for intent in activity.findall("intent-filter"):
            actions = {n.get(ANDROID + "name") for n in intent.findall("action")}
            categories = {n.get(ANDROID + "name") for n in intent.findall("category")}
            if ("android.intent.action.MAIN" in actions and
                    "android.intent.category.LAUNCHER" in categories):
                launchers.append(activity.get(ANDROID + "targetActivity")
                                 if activity.tag == "activity-alias"
                                 else activity.get(ANDROID + "name"))
    require(launchers == [".MainActivity"],
            "Unexpected launcher or legacy launcher: " + str(launchers))
    require(app.get(ANDROID + "label") == "${appLabel}",
            "App label placeholder changed")


def check_build_identity():
    gradle = BUILD.read_text(encoding="utf-8")
    require("namespace 'com.study.pwjarvis'" in gradle, "Namespace changed")
    require("applicationId = isPreview ? 'com.study.tweek.preview' : 'com.study.tweek'" in gradle,
            "Stable TWEAK package or isolated preview ID changed")
    require("applicationIdSuffix '.dev'" in gradle and "debuggable false" in gradle
            and "signingConfigs.debug" not in gradle,
            "Debug signing must be isolated from both release packages")
    require("hasPersistentDevSigning" in gradle
            and "signingConfig signingConfigs.tweakDev" in gradle,
            "Tweak Dev must use its dedicated persistent signing identity in CI")
    require("project.hasProperty('pwstudyPreview')" in gradle,
            "Preview package property removed")
    require("com.google.android.gms:play-services-ads" not in gradle,
            "Ad SDK dependency introduced")


def check_entrypoints():
    home = source("MainActivity")
    entries = {
        "PDF reader": "choosePdf(PICK_READER_PDF)",
        "video player": "this::chooseVideo",
        "Telegram": "open(TelegramViewerActivity.class)",
        "settings": "open(SettingsActivity.class)",
        "offline library": "open(LibraryActivity.class)",
        "PDF manager": "open(PdfManagerActivity.class)",
        "File manager": "open(FileManagerActivity.class)",
    }
    for feature, symbol in entries.items():
        require(symbol in home, "Missing home entry: " + feature)
    settings = source("SettingsActivity")
    require("HomeCustomizationActivity.class" in settings,
            "Home customization settings link missing")
    require("PdfToolbarEditorActivity.class" in settings,
            "PDF toolbar settings link missing")
    for symbol in ("LauncherIcons.select(this, alias)", "chooseAppIcon", "Black hole", "showDashboardSafely", "Deep search"):
        require(symbol in settings, "Settings/icon regression: " + symbol)
    for symbol in ("Home-screen photo shortcut", "PhotoShortcutDialog", "chooseNamedLauncherShade"):
        require(symbol not in settings, "Removed icon setting is visible: " + symbol)
    require("FullSpectrumPicker.show(" in source("CustomizationActivity"), "Missing interface colour wheel")
    manager = source("PdfManagerActivity")
    for symbol in ("useAutomaticStorage", "automaticFolders", "hasStorageAccess", "addFolderChip", "folderFilter"):
        require(symbol in manager, "Automatic PDF folders regression: " + symbol)
    pdf = source("PdfActivity")
    rendering = (JAVA / "PdfRenderSession.kt").read_text(encoding="utf-8")
    require("PdfRenderer(fd)" in rendering and "page.render(" in rendering, "Missing PDF rendering backend")
    for symbol in ("PdfRenderSession", "ScaleGestureDetector", "updateImageMatrix"):
        require(symbol in pdf, "PDF feature entry missing: " + symbol)
    player = source("PlayerActivity")
    for symbol in ("ExoPlayer", "onConfigurationChanged", "enterFullscreen",
                   "OfflineVideoLibrary"):
        require(symbol in player, "Player feature entry missing: " + symbol)
    source("TelegramViewerActivity")


def check_no_ad_regressions():
    prohibited = (
        "com.google.android.gms.ads", "play-services-ads",
        "StudyAdManager", "StudyAdClock",
    )
    for path in JAVA.rglob("*.java"):
        content = path.read_text(encoding="utf-8")
        for term in prohibited:
            require(term not in content, "Ad code in " + str(path.relative_to(ROOT)))


def main():
    check_manifest()
    check_build_identity()
    check_entrypoints()
    check_no_ad_regressions()
    if errors:
        for issue in errors:
            print("FAIL:", issue, file=sys.stderr)
        return 1
    print("PASS: static TWEAK preview identity/navigation/ad safeguards")
    print("NOTE: APK build and Android runtime validation still required")
    return 0


if __name__ == "__main__":
    sys.exit(main())
