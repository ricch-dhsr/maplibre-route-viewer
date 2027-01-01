package com.routeviewer.maplibre;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import java.io.*;
import java.util.*;

/** Optional catalog snapshot. Never writes the selected or default source database. */
final class DeliverySearchCatalog {
    static final String DEFAULT_PATH="/storage/emulated/0/Oil address/Address_Redesign/Oil_Route_Production.sqlite";
    final List<OfflineSearchRules.Entry> known=new ArrayList<>(), gis=new ArrayList<>();
    static DeliverySearchCatalog load(Context context,String uri) throws Exception {
        File tmp=File.createTempFile("delivery_catalog_",".sqlite",context.getCacheDir());
        try {
            File source=uri==null?new File(DEFAULT_PATH):null;
            if(source!=null&&(!source.canRead()||!source.isFile()))throw new IOException("No optional database selected");
            if(source!=null&&new File(source.getPath()+"-wal").length()>0)throw new IOException("Choose a closed database snapshot");
            long modified=source==null?0:source.lastModified();
            long expected=source==null?0:source.length();
            try(InputStream in=source==null?context.getContentResolver().openInputStream(Uri.parse(uri)):new FileInputStream(source);
                OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))) {
                if(in==null)throw new IOException("Cannot open database");
                byte[] buf=new byte[65536];int n;long total=0;
                while((n=in.read(buf))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedException();total+=n;if(total>200L*1024*1024)throw new IOException("Snapshot too large");out.write(buf,0,n);}
            }
            if(source!=null&&(source.lastModified()!=modified||source.length()!=expected||new File(source.getPath()+"-wal").length()>0))throw new IOException("Database changed while reading");
            return read(tmp);
        } finally {tmp.delete();new File(tmp.getPath()+"-journal").delete();}
    }
    private static String s(Cursor c,int i){String x=c.getString(i);return x==null?"":x.trim();}
    private static boolean exists(SQLiteDatabase db,String name){try(Cursor c=db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",new String[]{name})){return c.moveToFirst();}}
    private static void interrupted() throws InterruptedException {if(Thread.currentThread().isInterrupted())throw new InterruptedException();}
    static DeliverySearchCatalog read(File file) throws Exception {
        DeliverySearchCatalog out=new DeliverySearchCatalog();
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(file.getPath(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
            if(exists(db,"manual_integration_fixture")||!exists(db,"locations")||!exists(db,"aliases")||!exists(db,"massgis"))throw new IOException("Not a production snapshot");
            try(Cursor c=db.rawQuery("SELECT l.id,l.address,l.lookup_key,l.lat,l.lon,a.alias FROM locations l LEFT JOIN aliases a ON a.location_id=l.id ORDER BY l.id",null)){
                long last=-1;String address="";double lat=0,lon=0;List<String> aliases=new ArrayList<>();
                while(c.moveToNext()){
                    interrupted();long id=c.getLong(0);
                    if(id!=last){addKnown(out,last,address,lat,lon,aliases);last=id;address=s(c,1);lat=c.isNull(3)?Double.NaN:c.getDouble(3);lon=c.isNull(4)?Double.NaN:c.getDouble(4);aliases=new ArrayList<>();aliases.add(s(c,2));}
                    if(!s(c,5).isEmpty())aliases.add(s(c,5));
                }
                addKnown(out,last,address,lat,lon,aliases);
            }
            try(Cursor c=db.rawQuery("SELECT id,number,street,unit,site,town,community,zip,point_type,lat,lon,lookup_key FROM massgis",null)){
                while(c.moveToNext()){
                    interrupted();if(c.isNull(9)||c.isNull(10))continue;
                    double lat=c.getDouble(9),lon=c.getDouble(10);String num=s(c,1),street=title(s(c,2)),unit=s(c,3),site=title(s(c,4)),town=title(s(c,5)),community=title(s(c,6)),zip=s(c,7);
                    if(!OfflineSearchRules.valid(lat,lon)||num.isEmpty()||street.isEmpty())continue;
                    boolean park=site.equalsIgnoreCase("Leisure Woods")||site.toLowerCase(Locale.US).contains("river bend");
                    String label=num+" "+street+(unit.isEmpty()?"":(park?" Lot ":" Unit ")+unit)+", "+town+", MA "+zip;
                    List<String> alt=new ArrayList<>(Arrays.asList(num+" "+street+" "+unit+" "+site+" "+town+" "+community+" "+zip,s(c,11)));
                    if(!site.isEmpty()&&!unit.isEmpty())Collections.addAll(alt,unit+" "+site+" "+town+" "+community,site+" Lot "+unit+" "+town,site+" Unit "+unit+" "+town,num+" "+street+" Lot "+unit+" "+town,num+" "+street+" Unit "+unit+" "+town);
                    out.gis.add(new OfflineSearchRules.Entry(OfflineSearchRules.MASSGIS,c.getLong(0),label.trim(),"",lat,lon,alt));
                }
            }
        }
        return out;
    }
    private static void addKnown(DeliverySearchCatalog out,long id,String a,double lat,double lon,List<String> aliases){if(id>0&&!a.isEmpty()&&OfflineSearchRules.valid(lat,lon))out.known.add(new OfflineSearchRules.Entry(OfflineSearchRules.KNOWN,id,a,"",lat,lon,aliases));}
    private static String title(String value){
        // Preserve mixed-case street spellings and numeric/suffix tokens.
        if(!value.equals(value.toUpperCase(Locale.US)))return value;
        StringBuilder b=new StringBuilder();boolean start=true;
        for(char ch:value.toCharArray()){b.append(start?Character.toUpperCase(ch):Character.toLowerCase(ch));start=Character.isWhitespace(ch)||ch=='-'||ch=='\'';}
        return b.toString();
    }
}
