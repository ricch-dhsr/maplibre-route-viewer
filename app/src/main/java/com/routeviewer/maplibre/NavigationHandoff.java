package com.routeviewer.maplibre;

import java.util.Locale;

/** App-owned destination snapshot and logical floating-button state. */
final class NavigationHandoff {
    static final class Destination {
        final String address;
        final double lat;
        final double lon;

        Destination(String address, double lat, double lon) {
            if (address == null || address.isEmpty() || !Double.isFinite(lat) ||
                    !Double.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180)
                throw new IllegalArgumentException("Invalid navigation destination");
            this.address = address;
            this.lat = lat;
            this.lon = lon;
        }

        String googleCoordinates() {
            return String.format(Locale.US, "%.5f,%.5f", lat, lon);
        }

        String googleDirectionsUri() {
            return "https://maps.google.com/maps?daddr=" + googleCoordinates() + "&dirflg=d";
        }

        String originalCoordinates() {
            return Double.toString(lat) + "," + Double.toString(lon);
        }
    }

    enum TapAction { OPEN_OSMAND, RESEND_GOOGLE, WAIT_FOR_OSMAND, STALE_OVERLAY }

    private Destination current;
    private boolean googleEnabled;
    private boolean showingGoogle;
    private boolean osmLaunchPending;

    void begin(Destination destination, boolean prepareGoogle) {
        current = destination;
        googleEnabled = prepareGoogle;
        showingGoogle = false;
        osmLaunchPending = true;
    }

    Destination current() {
        return current;
    }

    boolean isCurrent(Destination destination) {
        return destination != null && current == destination;
    }

    /** Intent dispatch is not confirmation that Google loaded directions. */
    void googleDispatched(Destination destination) {
        if (isCurrent(destination)) showingGoogle = true;
    }

    void osmLaunchFinished(Destination destination, boolean dispatched) {
        if (!isCurrent(destination)) return;
        osmLaunchPending = false;
        if (dispatched) showingGoogle = false;
    }

    void osmBroughtForward() {
        showingGoogle = false;
    }

    TapAction floatingTap(Destination displayed) {
        if (displayed != current) return TapAction.STALE_OVERLAY;
        if (osmLaunchPending) return TapAction.WAIT_FOR_OSMAND;
        if (current == null || !googleEnabled || showingGoogle) return TapAction.OPEN_OSMAND;
        return TapAction.RESEND_GOOGLE;
    }

    void cancel() {
        current = null;
        googleEnabled = false;
        showingGoogle = false;
        osmLaunchPending = false;
    }
}
