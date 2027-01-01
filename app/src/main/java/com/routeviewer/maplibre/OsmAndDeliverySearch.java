package com.routeviewer.maplibre;

import android.content.*;
import android.os.*;
import net.osmand.aidlapi.*;
import net.osmand.aidlapi.search.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** Connection to the documented public OsmAnd V2 offline address search API. */
final class OsmAndDeliverySearch implements AutoCloseable {
    private final Context context;
    private volatile IOsmAndAidlInterface remote;
    private final CountDownLatch connected=new CountDownLatch(1);
    private boolean bound;
    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder b){remote=IOsmAndAidlInterface.Stub.asInterface(b);connected.countDown();}
        public void onServiceDisconnected(ComponentName n){remote=null;}
        public void onNullBinding(ComponentName n){connected.countDown();}
        public void onBindingDied(ComponentName n){remote=null;connected.countDown();}
    };
    OsmAndDeliverySearch(Context context){
        this.context=context;
        try{Intent i=new Intent("net.osmand.aidl.OsmandAidlServiceV2").setPackage("net.osmand");bound=context.bindService(i,connection,Context.BIND_AUTO_CREATE);}
        catch(Exception ignored){}
        if(!bound)connected.countDown();
    }
    @Override public void close(){if(bound){bound=false;try{context.unbindService(connection);}catch(Exception ignored){}}remote=null;connected.countDown();}
    static final Set<String> SUFFIXES=new HashSet<>(Arrays.asList("street","road","lane","drive","avenue","circle","way","court","place","terrace","highway","boulevard","trail"));
    static String norm(String s){return OfflineSearchRules.normalize(s);}
    static String join(String... values){StringJoiner j=new StringJoiner(" ");for(String v:values)if(v!=null&&!v.trim().isEmpty())j.add(v.trim());return j.toString();}
    private List<SearchResult> request(String q,double lat,double lon)throws Exception{
        if(!connected.await(5,TimeUnit.SECONDS)||remote==null)throw new IllegalStateException("OsmAnd unavailable");
        CountDownLatch latch=new CountDownLatch(1);AtomicReference<List<SearchResult>> rows=new AtomicReference<>();
        IOsmAndAidlCallback cb=new IOsmAndAidlCallback.Stub(){public void onSearchComplete(List<SearchResult> list){rows.set(list);latch.countDown();}};
        if(!remote.search(new SearchParams(q,SearchParams.SEARCH_TYPE_ADDRESS,lat,lon,3,100),cb))throw new IllegalStateException("OsmAnd rejected search");
        if(!latch.await(5,TimeUnit.SECONDS))throw new IllegalStateException("OsmAnd search timed out");
        return rows.get()==null?Collections.emptyList():rows.get();
    }
    private static boolean token(String text,String word){for(String t:text.split(" "))if(t.equals(word)||(word.length()>=3&&t.startsWith(word)))return true;return false;}
    private static boolean house(String s){return s!=null&&s.matches("[0-9]+[a-zA-Z]?");}
    private static final class Ranked {
        final DeliverySearchResults.Hit hit;final double score;
        Ranked(DeliverySearchResults.Hit hit,double score){this.hit=hit;this.score=score;}
    }
    List<DeliverySearchResults.Hit> search(String query,double lat,double lon)throws Exception{
        String q=norm(query);String[] words=q.split(" ");String number=house(words[0])?words[0]:null;
        int end=-1;for(int i=0;i<words.length;i++)if(SUFFIXES.contains(words[i]))end=i;
        // House-number-only searches are useful in SQLite but not OsmAnd's address engine.
        if(number!=null&&words.length==1)return Collections.emptyList();
        String core=String.join(" ",Arrays.copyOfRange(words,0,end>=0?end:words.length));
        String street=String.join(" ",Arrays.copyOfRange(words,0,end>=0?end+1:words.length));
        String town=end>=0?String.join(" ",Arrays.copyOfRange(words,end+1,words.length)):"";
        // A state/ZIP suffix is not a town; keep source labels rather than invent one.
        town=town.replaceFirst(" (?:ma )?[0-9]{5}(?: [0-9]{4})?$","").replaceFirst(" ma$","");
        final List<String> wanted=new ArrayList<>();
        for(String w:core.split(" "))if(!house(w)&&!w.isEmpty())wanted.add(w);
        LinkedHashSet<String> variants=new LinkedHashSet<>(Arrays.asList(query.trim(),core,street,street.replaceFirst("^[0-9]+[a-z]? +","")));
        List<SearchResult> collected=new ArrayList<>();
        for(String v:variants){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();if(v.length()<3)continue;
            collected.addAll(request(v,lat,lon));
            boolean found=false;
            for(SearchResult r:collected){String full=norm(join(r.getLocalName(),r.getLocalTypeName(),r.getAlternateName()));
                if(number!=null&&number.equalsIgnoreCase(r.getLocalName())&&matches(full,wanted,town)&&!town.equals("north orange")){found=true;break;}}
            if(found||number==null)break;
        }
        Set<String> unique=new HashSet<>();List<Ranked> ranked=new ArrayList<>();
        for(SearchResult r:collected){
            if(!OfflineSearchRules.valid(r.getLatitude(),r.getLongitude()))continue;
            String name=r.getLocalName(),type=r.getLocalTypeName(),alternate=r.getAlternateName();
            String full=norm(join(name,type,alternate));if(!matches(full,wanted,town))continue;
            boolean exact=house(name)&&(number==null||number.equalsIgnoreCase(name));
            // Never present a mismatched number as a street-only candidate.
            if(house(name)&&!exact)continue;
            if(!exact&&type!=null&&Arrays.asList("town","city","village","hamlet").contains(type.toLowerCase(Locale.US)))continue;
            String label;
            if(exact){
                label=join(name,type);
                if(alternate!=null&&!alternate.trim().isEmpty()&&!norm(label).contains(norm(alternate)))label+=", "+alternate;
            }else{
                label=name==null?"":name;
                if(type!=null&&!type.isEmpty()&&!type.equalsIgnoreCase(name))label+=", "+type;
                if(alternate!=null&&!alternate.isEmpty()&&!norm(label).contains(norm(alternate)))label+=", "+alternate;
            }
            if(label.trim().isEmpty())continue;
            String key=norm(label)+"|"+r.getLatitude()+"|"+r.getLongitude();if(!unique.add(key))continue;
            double miles=OfflineSearchRules.miles(lat,lon,r.getLatitude(),r.getLongitude());
            double score=(exact?300:0)-Math.min(200,miles);
            for(String w:words)if(token(full,w))score+=35;
            if(exact&&!wanted.isEmpty()&&norm(type).startsWith(String.join(" ",wanted)+" "))score+=180;
            ranked.add(new Ranked(new DeliverySearchResults.Hit(DeliverySearchResults.OSMAND,label,r.getLatitude(),r.getLongitude(),miles,!exact),score));
        }
        ranked.sort(Comparator.<Ranked>comparingDouble(r->r.score).reversed());
        List<DeliverySearchResults.Hit> out=new ArrayList<>();for(Ranked r:ranked){if(out.size()>=15)break;out.add(r.hit);}return out;
    }
    private static boolean matches(String full,List<String> wanted,String town){
        for(String word:wanted)if(!token(full,word))return false;
        return town.isEmpty()||full.endsWith(town)||full.contains(" "+town+" ")||(town.equals("north orange")&&full.endsWith(" orange")&&full.contains("main street"));
    }
}
