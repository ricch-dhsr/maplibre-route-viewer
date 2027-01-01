package com.routeviewer.maplibre;
import java.util.*;
public class DeliverySearchResultsTest {
    static DeliverySearchResults.Hit h(int src,String address,double lat,boolean street){return new DeliverySearchResults.Hit(src,address,lat,-72.3,1,street);}
    static void check(boolean pass,String msg){if(!pass)throw new AssertionError(msg);}
    public static void main(String[] args){
        var known=h(0,"41 South Main Street, Sampletown, MA 01234",42.50,false);
        var near=h(1,"41 South Main St, Sampletown, MA 01234",42.50002,false);
        var conflict=h(1,"41 South Main St, Sampletown, MA 01234",42.51,false);
        var unit=h(1,"41 South Main St Unit 2, Sampletown, MA 01234",42.50,false);
        var otherTown=h(1,"41 South Main St, Other Town, MA",42.50,false);
        var street=h(2,"South Main Street, Sampletown",42.50,true);
        var result=DeliverySearchResults.combine(Arrays.asList(known,near,conflict,unit,otherTown),Arrays.asList(street),"41 south");
        check(result.size()==4,"Only matching near provider duplicate and street-only fallback removed");
        check(result.get(0)==known&&result.contains(conflict)&&result.contains(unit)&&result.contains(otherTown),"Known Good first, conflicts and distinct identities preserved");
        check(DeliverySearchResults.combine(Collections.emptyList(),Arrays.asList(street),"41 south").size()==1,"Street-only fallback retained when no house");
        check(DeliverySearchResults.combine(Collections.emptyList(),Collections.emptyList(),"41 south").isEmpty(),"Offline source absent");
        System.out.println("Driver search display rules PASS");
    }
}
