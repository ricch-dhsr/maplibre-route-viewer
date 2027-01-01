package com.routeviewer.maplibre;

import java.text.Normalizer;
import java.util.*;

/** Pure, read-only search/ranking rules; no Android or database dependencies. */
public final class OfflineSearchRules {
    private OfflineSearchRules() {}
    public static final int KNOWN = 0, MASSGIS = 1;
    private static final Map<String,String> ABBR = new HashMap<>();
    static {
        String[][] pairs = {{"st","street"},{"rd","road"},{"ln","lane"},{"dr","drive"},{"ave","avenue"},{"hwy","highway"},{"ct","court"},{"cir","circle"},{"pl","place"},{"ter","terrace"},{"n","north"},{"s","south"},{"e","east"},{"w","west"},{"apartment","apt"}};
        for (String[] p : pairs) ABBR.put(p[0], p[1]);
    }
    public static String normalize(String raw) {
        String s = Normalizer.normalize(raw == null ? "" : raw, Normalizer.Form.NFKD)
            .toLowerCase(Locale.US).replaceAll("\\p{M}+", "").replaceAll("[^a-z0-9]+", " ").trim();
        if(s.isEmpty()) return "";
        StringBuilder out=new StringBuilder();
        for(String word:s.split(" +")) {
            if(out.length()>0)out.append(' ');
            out.append(ABBR.getOrDefault(word,word));
        }
        return out.toString();
    }
    public static boolean valid(double lat,double lon) {
        return Double.isFinite(lat)&&Double.isFinite(lon)&&lat>=-90&&lat<=90&&lon>=-180&&lon<=180&&!(lat==0&&lon==0);
    }
    public static final class Entry {
        public final int source;
        public final long id;
        public final String address, detail;
        public final double lat,lon;
        private final String[] keys;
        private final String[] variants;
        public Entry(int source,long id,String address,String detail,double lat,double lon,Collection<String> alternatives) {
            if(!valid(lat,lon)||address==null||address.trim().isEmpty()) throw new IllegalArgumentException("Invalid address point");
            this.source=source;this.id=id;this.address=address;this.detail=detail;this.lat=lat;this.lon=lon;
            LinkedHashMap<String,String> normalized=new LinkedHashMap<>();
            normalized.put(normalize(address),address);
            if(alternatives!=null)for(String a:alternatives) {String k=normalize(a);if(!k.isEmpty())normalized.putIfAbsent(k,a);}
            keys=normalized.keySet().toArray(new String[0]);variants=normalized.values().toArray(new String[0]);
        }
    }
    public static final class Hit {
        public final Entry entry;
        public final String matched;
        public final int quality;
        public final double miles;
        Hit(Entry entry,String matched,int quality,double miles){this.entry=entry;this.matched=matched;this.quality=quality;this.miles=miles;}
    }
    private static boolean number(String s){return s.matches("[0-9]+[a-z]?");}
    private static int rank(String key,String query,String[] words,boolean leadingNumber) {
        if(key.isEmpty())return -1;
        if(leadingNumber){
            int space=key.indexOf(' ');
            String first=space<0?key:key.substring(0,space);
            if(words.length==1){if(!first.startsWith(words[0]))return -1;}
            else if(!first.equals(words[0]))return -1;
        }
        String padded=" "+key+" ";
        int exact=0;
        for(int i=0;i<words.length;i++){
            String w=words[i];
            if(padded.contains(" "+w+" ")){exact++;continue;}
            // Numeric qualifiers must not silently match a different unit; only the
            // final, still-being-typed token can be a prefix.
            if(number(w) && i!=words.length-1)return -1;
            if(!padded.contains(" "+w))return -1;
        }
        return (key.equals(query)?1000:key.startsWith(query+" ")?700:key.startsWith(query)?500:200)+exact*15;
    }
    public static double miles(double lat,double lon,double a,double b) {
        double d=Math.toRadians(a-lat),e=Math.toRadians(b-lon);
        double x=Math.sin(d/2)*Math.sin(d/2)+Math.cos(Math.toRadians(lat))*Math.cos(Math.toRadians(a))*Math.sin(e/2)*Math.sin(e/2);
        return 3958.76*2*Math.asin(Math.sqrt(Math.min(1,Math.max(0,x))));
    }
    public static List<Hit> search(List<Entry> entries,String text,double lat,double lon,int limit) {
        String q=normalize(text);
        if(q.length()<3||limit<=0)return Collections.emptyList();
        String[] words=q.split(" ");
        boolean leading=number(words[0]);
        Comparator<Hit> best=Comparator.<Hit>comparingInt(h->h.quality).reversed()
            .thenComparingDouble(h->h.miles).thenComparing(h->h.entry.address,String.CASE_INSENSITIVE_ORDER).thenComparingLong(h->h.entry.id);
        PriorityQueue<Hit> top=new PriorityQueue<>(limit,best.reversed());
        for(Entry e:entries) {
            if(Thread.currentThread().isInterrupted())return Collections.emptyList();
            int quality=-1;String match=e.address;
            for(int i=0;i<e.keys.length;i++){
                int score=rank(e.keys[i],q,words,leading);
                if(score>quality){quality=score;match=e.variants[i];}
            }
            if(quality<0)continue;
            Hit h=new Hit(e,match,quality,miles(lat,lon,e.lat,e.lon));
            if(top.size()<limit)top.add(h);
            else if(best.compare(h,top.peek())<0){top.poll();top.add(h);}
        }
        List<Hit> result=new ArrayList<>(top);result.sort(best);return result;
    }
}
