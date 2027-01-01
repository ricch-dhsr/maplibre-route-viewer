package com.routeviewer.maplibre;

public final class DeliverySearchStatusTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static DeliverySearchStatus s(boolean valid,boolean pending,boolean load,boolean local,boolean osm,int n,String db,String os){
        return DeliverySearchStatus.resolve(valid,pending,load,local,osm,n,db,os);
    }
    public static void main(String[] args){
        check(s(false,false,false,false,false,0,"","").tone==DeliverySearchStatus.Tone.IDLE,"idle");
        check(s(false,false,true,false,false,0,"","").tone==DeliverySearchStatus.Tone.BUSY,"preload");
        check(s(true,true,false,false,false,0,"","").tone==DeliverySearchStatus.Tone.BUSY,"debounce");
        DeliverySearchStatus partial=s(true,false,true,false,false,7,"","");
        check(partial.tone==DeliverySearchStatus.Tone.BUSY&&partial.title.contains("PLEASE WAIT")&&partial.detail.contains("Known Good")&&partial.detail.contains("More results"),"OsmAnd results must not imply completion while DB loads");
        check(s(true,false,false,true,false,7,"","").tone==DeliverySearchStatus.Tone.BUSY,"local pending");
        check(s(true,false,false,false,true,3,"","").tone==DeliverySearchStatus.Tone.BUSY,"OsmAnd pending");
        check(s(true,false,false,false,false,8,"","").tone==DeliverySearchStatus.Tone.COMPLETE,"both complete");
        check(s(true,false,false,false,false,5,"OsmAnd only","").tone==DeliverySearchStatus.Tone.COMPLETE,"OsmAnd only intentionally");
        check(s(true,false,false,false,false,5,"OsmAnd only — optional database unavailable","").tone==DeliverySearchStatus.Tone.WARNING,"fallback warning");
        check(s(true,false,false,false,false,0,"","").title.contains("No matching"),"complete no results");
        check(s(true,false,false,false,false,0,"OsmAnd only — optional database unavailable","OsmAnd unavailable").tone==DeliverySearchStatus.Tone.WARNING,"both unavailable");
        System.out.println("Delivery search status tests PASS");
    }
}
