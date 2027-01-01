package com.routeviewer.maplibre;

import java.util.*;

/** Pure driver result presentation/selection rules. */
final class DeliverySearchResults {
    static final int KNOWN=0,MASSGIS=1,OSMAND=2;
    static final class Hit {
        final int source;final String address;final double lat,lon,miles;final boolean streetOnly;
        Hit(int source,String address,double lat,double lon,double miles,boolean streetOnly){this.source=source;this.address=address;this.lat=lat;this.lon=lon;this.miles=miles;this.streetOnly=streetOnly;}
        String badge(){return source==KNOWN?"Known Good":source==MASSGIS?"MassGIS • Unverified":streetOnly?"OsmAnd • Street only":"OsmAnd • Unverified";}
    }
    static String identity(String a){return OfflineSearchRules.normalize(a).replaceFirst(" (?:ma )?[0-9]{5}(?: [0-9]{4})?$","").replaceFirst(" ma$","");}
    static List<Hit> combine(List<Hit> local,List<Hit> osm,String query){
        List<Hit> all=new ArrayList<>(local);all.addAll(osm);
        boolean numeric=OfflineSearchRules.normalize(query).matches("^[0-9]+[a-z]?(?: .*)?$");
        boolean hasHouse=false;for(Hit h:all)if(!h.streetOnly)hasHouse=true;
        List<Hit> result=new ArrayList<>();
        outer:for(Hit h:all){
            if(numeric&&hasHouse&&h.streetOnly)continue;
            // Only merge identical full delivery identities with closely agreeing coordinates.
            // Never collapse different apartments, lots, town variants or displaced points.
            for(Hit prior:result)if(prior.source!=h.source&&prior.streetOnly==h.streetOnly&&identity(prior.address).equals(identity(h.address))&&OfflineSearchRules.miles(prior.lat,prior.lon,h.lat,h.lon)*1609.344<=10)continue outer;
            result.add(h);
        }
        return result;
    }
}
