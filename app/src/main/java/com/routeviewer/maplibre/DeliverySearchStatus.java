package com.routeviewer.maplibre;

/** Presentation only: indicate pending work until every enabled search source finishes. */
final class DeliverySearchStatus {
    enum Tone { IDLE, BUSY, COMPLETE, WARNING }
    final Tone tone;
    final String title,detail;
    DeliverySearchStatus(Tone tone,String title,String detail) {
        this.tone=tone;this.title=title;this.detail=detail;
    }
    static DeliverySearchStatus resolve(boolean validQuery,boolean queued,boolean loading,
                                        boolean localBusy,boolean osmBusy,int count,
                                        String dbStatus,String osmStatus) {
        if(!validQuery) {
            if(loading)return new DeliverySearchStatus(Tone.BUSY,"Preparing address database","Loading Known Good and MassGIS addresses • Enter at least 3 characters");
            return new DeliverySearchStatus(Tone.IDLE,"Enter at least 3 characters",dbStatus);
        }
        if(queued||loading||localBusy||osmBusy) {
            String source=loading?"Loading Known Good and MassGIS addresses…":
                localBusy?"Searching Known Good and MassGIS…":osmBusy?"Searching OsmAnd…":"Preparing your search…";
            return new DeliverySearchStatus(Tone.BUSY,"STILL SEARCHING — PLEASE WAIT",
                source+(count>0?" More results may appear.":""));
        }
        boolean warning=!osmStatus.isEmpty()||dbStatus.contains("unavailable")||dbStatus.contains("failed");
        String sources=dbStatus+(dbStatus.isEmpty()||osmStatus.isEmpty()?"":" • ")+osmStatus;
        if(count==0) {
            return new DeliverySearchStatus(warning?Tone.WARNING:Tone.COMPLETE,
                warning?"No results — search source unavailable":"SEARCH COMPLETE — No matching addresses",sources);
        }
        if(warning)return new DeliverySearchStatus(Tone.WARNING,"Search finished — Tap an address",sources);
        return new DeliverySearchStatus(Tone.COMPLETE,"SEARCH COMPLETE — Tap an address",sources);
    }
}
