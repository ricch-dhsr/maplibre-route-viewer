package com.orangeoil.importtest;

public final class NotificationFilterTest {
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        check(NotificationFilter.hasPackageName("fresh copy (1).oilroute"),"route");
        check(NotificationFilter.hasPackageName("Download complete: Sample.OILDB"),"db case");
        check(NotificationFilter.hasPackageName("Downloaded 'route.oilroute'"),"quoted");
        check(NotificationFilter.hasPackageName("route.oilroute\nDownload complete"),"multiline");
        check(!NotificationFilter.hasPackageName("route.oilroute.exe"),"extra extension");
        check(!NotificationFilter.hasPackageName("not a route.zip"),"unrelated");
        check(!NotificationFilter.hasPackageName(null),"null");
        check(NotificationFilter.systemDownloader("com.android.providers.downloads"),"AOSP");
        check(NotificationFilter.systemDownloader("com.sec.android.app.myfiles"),"Samsung");
        check(NotificationFilter.candidateSource("com.google.android.gm"),"Gmail");
        check(!NotificationFilter.candidateSource("com.unknown.app"),"unrelated source");
        System.out.println("Notification filter tests passed");
    }
}
