package com.orangeoil.importtest;

import java.util.regex.Pattern;

final class NotificationFilter {
    private static final Pattern PACKAGE_SUFFIX = Pattern.compile(
        "\\.(oilroute|oildb)(?=$|[\\s\\\"'’”):;,\\]…])", Pattern.CASE_INSENSITIVE);
    static boolean hasPackageName(CharSequence text) {
        return text != null && PACKAGE_SUFFIX.matcher(text).find();
    }
    static boolean isDownloadStatus(CharSequence value) {
        if (value == null) return false;
        String s=value.toString().trim();
        return "Download complete".equalsIgnoreCase(s) || "Download completed".equalsIgnoreCase(s)
            || "Downloading".equalsIgnoreCase(s) || "Download failed".equalsIgnoreCase(s);
    }
    static boolean systemDownloader(String pkg) {
        return "com.android.providers.downloads".equals(pkg)
            || "com.android.providers.downloads.ui".equals(pkg)
            || "com.google.android.providers.downloads".equals(pkg)
            || "com.google.android.providers.downloads.ui".equals(pkg)
            || "com.sec.android.app.myfiles".equals(pkg)
            || "com.samsung.android.app.myfiles".equals(pkg);
    }
    static boolean candidateSource(String pkg) {
        return systemDownloader(pkg) || "com.google.android.gm".equals(pkg);
    }
    static String limited(CharSequence value) {
        if (value == null) return "(none)";
        String s = value.toString().replace('\n',' ').replace('\r',' ');
        return s.length() > 400 ? s.substring(0,400) + "…" : s;
    }
}
