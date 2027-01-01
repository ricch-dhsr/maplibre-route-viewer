package com.routeviewer.maplibre;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.Executors;

/** Process-scoped optional snapshot cache; never holds an Activity or edits the snapshot. */
final class DeliverySearchCache {
    private static DeliveryCatalogCache<DeliverySearchCatalog> instance;
    private DeliverySearchCache(){}
    static synchronized DeliveryCatalogCache<DeliverySearchCatalog> get(Context context){
        if(instance==null){
            Context app=context.getApplicationContext();
            Handler main=new Handler(Looper.getMainLooper());
            instance=new DeliveryCatalogCache<>(new DeliveryCatalogCache.Backend<DeliverySearchCatalog>(){
                public String stamp(String source)throws Exception{return sourceStamp(app,source);}
                public DeliverySearchCatalog load(String source)throws Exception{return DeliverySearchCatalog.load(app,source);}
                public void event(String message){Log.i("DeliverySearchCache",message);}
            },Executors.newSingleThreadExecutor(r->new Thread(()->{
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                r.run();
            },"delivery-catalog-cache")),main::post);
        }
        return instance;
    }
    private static String sourceStamp(Context context,String selected)throws IOException{
        if(selected==null){
            File file=new File(DeliverySearchCatalog.DEFAULT_PATH);
            if(!file.isFile()||!file.canRead())throw new IOException("Default snapshot unavailable");
            if(new File(file.getPath()+"-wal").length()>0)throw new IOException("Choose a closed database snapshot");
            return file.lastModified()+":"+file.length();
        }
        Uri uri=Uri.parse(selected);
        // Some document providers do not expose modification times. In that case
        // reuse the process cache and let explicit re-selection force a reload.
        String modified="?",size="?";
        try(Cursor c=context.getContentResolver().query(uri,new String[]{DocumentsContract.Document.COLUMN_LAST_MODIFIED,OpenableColumns.SIZE},null,null,null)){
            if(c!=null){
                if(!c.moveToFirst())throw new IOException("Selected snapshot unavailable");
                int m=c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED),s=c.getColumnIndex(OpenableColumns.SIZE);
                if(m>=0&&!c.isNull(m)&&c.getLong(m)>0)modified=Long.toString(c.getLong(m));
                if(s>=0&&!c.isNull(s)&&c.getLong(s)>=0)size=Long.toString(c.getLong(s));
            }
        }catch(IllegalArgumentException|UnsupportedOperationException ignored){}
        return modified+":"+size;
    }
}
