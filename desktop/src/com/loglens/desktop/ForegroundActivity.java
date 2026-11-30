package com.loglens.desktop;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses foreground markers without reading components from the back stack. */
final class ForegroundActivity {
    private static final String COMPONENT = "([A-Za-z0-9_][A-Za-z0-9_.-]*)/([.]?[A-Za-z_$][A-Za-z0-9_.$]*)(?=[\\s}])";
    private static final String RECORD = "\\s*ActivityRecord\\{\\S+\\s+(?:u\\d+\\s+)?" + COMPONENT;
    private static final Pattern GLOBAL = Pattern.compile("(?m)^\\s*ResumedActivity\\s*[:=]" + RECORD);
    private static final Pattern TOP = Pattern.compile("(?m)^\\s*(?:mTopResumedActivity|topResumedActivity)\\s*[:=]" + RECORD);
    private static final Pattern LEGACY = Pattern.compile("(?m)^\\s*mResumedActivity\\s*[:=]" + RECORD);
    private static final Pattern FOCUSED = Pattern.compile("(?m)^\\s*mCurrentFocus\\s*=\\s*Window\\{\\S+\\s+(?:u\\d+\\s+)?" + COMPONENT);

    final String packageId, className;
    final boolean focusedWindow;

    private ForegroundActivity(String packageId, String name, boolean focusedWindow) {
        this.packageId = packageId;
        this.className = name.startsWith(".") ? packageId + name : name;
        this.focusedWindow = focusedWindow;
    }

    String component() { return packageId + "/" + className; }

    static ForegroundActivity resumed(String dump) {
        for (Pattern marker : new Pattern[]{GLOBAL, TOP, LEGACY}) {
            ForegroundActivity match = find(dump, marker, false);
            if (match != null) return match;
        }
        return null;
    }

    static ForegroundActivity focused(String dump) { return find(dump, FOCUSED, true); }

    private static ForegroundActivity find(String dump, Pattern marker, boolean source) {
        Matcher match = marker.matcher(dump);
        if (!match.find() || !AppInfo.validId(match.group(1))) return null;
        return new ForegroundActivity(match.group(1), match.group(2), source);
    }
}
