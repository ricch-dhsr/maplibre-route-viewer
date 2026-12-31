package com.routeviewer.maplibre;
import java.util.Locale;

public class NavigationHandoffTest {
    private static int passed = 0;
    private static void eq(Object got, Object want) {
        if (!want.equals(got)) throw new AssertionError("Expected " + want + ", got " + got);
        passed++;
    }
    private static void yes(boolean pass) {
        if (!pass) throw new AssertionError("Check failed");
        passed++;
    }
    private static void invalid(double lat, double lon) {
        try { new NavigationHandoff.Destination("Test", lat, lon); }
        catch (IllegalArgumentException expected) { passed++; return; }
        throw new AssertionError("Invalid point accepted");
    }
    public static void main(String[] args) {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.FRANCE);
            var a = new NavigationHandoff.Destination("Stop A", 42.58529809445889, -72.33331563013391);
            var b = new NavigationHandoff.Destination("Stop B", 42.58554, -72.33255);
            var c = new NavigationHandoff.Destination("Stop C", 42.5853, -72.3333);
            eq(a.googleCoordinates(), "42.58530,-72.33332");
            eq(a.googleDirectionsUri(), "https://maps.google.com/maps?daddr=42.58530,-72.33332&dirflg=d");
            eq(a.originalCoordinates(), "42.58529809445889,-72.33331563013391");
            eq(b.googleCoordinates(),"42.58554,-72.33255");
            eq(c.googleCoordinates(),"42.58530,-72.33330");
            eq(c.googleDirectionsUri(),"https://maps.google.com/maps?daddr=42.58530,-72.33330&dirflg=d");
            yes(!a.googleDirectionsUri().contains("api=1"));
            invalid(Double.NaN,-72); invalid(42,Double.POSITIVE_INFINITY); invalid(91,-72); invalid(42,-181);
            NavigationHandoff n = new NavigationHandoff();
            eq(n.floatingTap(null),NavigationHandoff.TapAction.OPEN_OSMAND);
            n.begin(a,true);
            yes(n.isCurrent(a));
            eq(n.floatingTap(a),NavigationHandoff.TapAction.WAIT_FOR_OSMAND);
            n.googleDispatched(a);
            n.osmLaunchFinished(a,true);
            eq(n.floatingTap(a),NavigationHandoff.TapAction.RESEND_GOOGLE);
            /* Launch failure must not toggle to an imaginary Google foreground. */
            eq(n.floatingTap(a),NavigationHandoff.TapAction.RESEND_GOOGLE);
            n.googleDispatched(a);
            eq(n.floatingTap(a),NavigationHandoff.TapAction.OPEN_OSMAND);
            n.osmBroughtForward();
            eq(n.floatingTap(a),NavigationHandoff.TapAction.RESEND_GOOGLE);
            eq(n.current().googleDirectionsUri(),a.googleDirectionsUri());
            /* Next stop supersedes old overlay and delayed callbacks. */
            n.begin(b,true);
            yes(!n.isCurrent(a));
            eq(n.floatingTap(a),NavigationHandoff.TapAction.STALE_OVERLAY);
            n.googleDispatched(a);
            n.osmLaunchFinished(a,true);
            eq(n.floatingTap(b),NavigationHandoff.TapAction.WAIT_FOR_OSMAND);
            /* Failed pre-prepare still allows the explicit Google tap. */
            n.osmLaunchFinished(b,true);
            eq(n.floatingTap(b),NavigationHandoff.TapAction.RESEND_GOOGLE);
            eq(n.current().googleDirectionsUri(),b.googleDirectionsUri());
            n.googleDispatched(b);
            eq(n.floatingTap(b),NavigationHandoff.TapAction.OPEN_OSMAND);
            n.cancel();
            eq(n.floatingTap(b),NavigationHandoff.TapAction.STALE_OVERLAY);
            eq(n.floatingTap(null),NavigationHandoff.TapAction.OPEN_OSMAND);
            n.googleDispatched(b);
            n.osmLaunchFinished(b,true);
            eq(n.floatingTap(null),NavigationHandoff.TapAction.OPEN_OSMAND);
            /* Respect the existing Google preparation setting. */
            n.begin(c,false);
            n.osmLaunchFinished(c,true);
            eq(n.floatingTap(c),NavigationHandoff.TapAction.OPEN_OSMAND);
            n.begin(c,true);
            n.googleDispatched(c);
            n.osmLaunchFinished(c,false);
            eq(n.floatingTap(c),NavigationHandoff.TapAction.OPEN_OSMAND);
            n.osmBroughtForward();
            eq(n.floatingTap(c),NavigationHandoff.TapAction.RESEND_GOOGLE);
            eq(c.originalCoordinates(),"42.5853,-72.3333");
            System.out.println("PASS: " + passed + " Google destination and handoff checks");
        } finally { Locale.setDefault(previous); }
    }
}
