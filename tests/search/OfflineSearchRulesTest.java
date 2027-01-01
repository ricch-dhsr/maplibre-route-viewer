package com.routeviewer.maplibre;
import java.util.*;
public class OfflineSearchRulesTest {
    static OfflineSearchRules.Entry entry(int source,long id,String addr,double lat,String... aliases){
        return new OfflineSearchRules.Entry(source,id,addr,"",lat,-72.3,Arrays.asList(aliases));
    }
    static void check(boolean pass,String message){if(!pass)throw new AssertionError(message);}
    public static void main(String[] args){
        List<OfflineSearchRules.Entry> rows=Arrays.asList(
            entry(0,1,"41 South Example Street, Sampletown, MA",42.49,"41 S Example St Sampletown"),
            entry(0,2,"410 South Example Street, Sampletown, MA",42.49),
            entry(0,3,"57 Sample Street Apt 1, Sampletown, MA",42.59),
            entry(0,4,"57 Sample Street Apt 2, Sampletown, MA",42.59),
            entry(0,5,"22 Fictional Road, Sampletown, MA",42.50,"22 Fictionel Rd Sampletown"),
            entry(1,6,"519 East Example Street Lot 102, Sampletown, MA",42.57,"102 Example Park Sampletown","Example Park Lot 102 Sampletown"),
            entry(1,7,"519 East Example Street Lot 103, Sampletown, MA",42.57,"103 Example Park Sampletown","Example Park Lot 103 Sampletown"),
            entry(1,8,"41 South Example Street, Sampletown, MA",42.51)
        );
        check(OfflineSearchRules.search(rows,"41 south",42.5,-72.3,20).size()==2,"house number exact, differing provider preserved");
        check(OfflineSearchRules.search(rows,"57 sam",42.5,-72.3,20).size()==2,"coincident distinct delivery identities");
        check(OfflineSearchRules.search(rows,"22 fictionel",42.5,-72.3,20).get(0).entry.id==5,"alias match");
        check(OfflineSearchRules.search(rows,"102 example",42.5,-72.3,20).get(0).entry.id==6,"park lot name+number");
        check(OfflineSearchRules.search(rows,"example park lot 102",42.5,-72.3,20).get(0).entry.id==6,"park name first");
        check(OfflineSearchRules.search(rows,"519 E Example St lot 102",42.5,-72.3,20).get(0).entry.id==6,"street/lot alias");
        check(OfflineSearchRules.search(Collections.emptyList(),"41 south",42.5,-72.3,20).isEmpty(),"optional database");
        check(OfflineSearchRules.search(rows,"41",42.5,-72.3,20).isEmpty(),"minimum query");
        check(!OfflineSearchRules.valid(Double.NaN,-72)&&!OfflineSearchRules.valid(0,0),"invalid coordinates");
        List<OfflineSearchRules.Entry> many=new ArrayList<>();
        for(int i=1;i<=52000;i++)many.add(entry(1,100+i,i+" Example Road, Test, MA",42.5));
        long start=System.nanoTime();
        check(OfflineSearchRules.search(many,"123 example",42.5,-72.3,15).get(0).entry.id==223,"synthetic 52k database");
        System.out.println("Combined search rules PASS; synthetic 52k query ms="+(System.nanoTime()-start)/1000000);
    }
}
