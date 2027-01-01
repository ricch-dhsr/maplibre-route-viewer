package com.routeviewer.maplibre;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

/** Driver-facing address search. Results are transient; the route is never edited here. */
final class DeliverySearchDialog {
    interface Actions { void selected(DeliverySearchResults.Hit hit,String query); void paste(); }
    private final MainActivity activity;private final Actions actions;private final double lat,lon;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService dbWorker=Executors.newSingleThreadExecutor(),osmWorker=Executors.newSingleThreadExecutor();
    private final OsmAndDeliverySearch osm;
    private AlertDialog dialog;private EditText input;private TextView status;private LinearLayout results;
    private DeliverySearchCatalog catalog;private boolean closed,loading,dbAvailable,localBusy,osmBusy;
    private String dbStatus="",osmStatus="";
    private List<DeliverySearchResults.Hit> local=Collections.emptyList(),osmHits=Collections.emptyList();
    private int generation;private Runnable pending;private Future<?> localTask,osmTask;
    DeliverySearchDialog(MainActivity activity,double lat,double lon,Actions actions){
        this.activity=activity;this.lat=lat;this.lon=lon;this.actions=actions;osm=new OsmAndDeliverySearch(activity);
    }
    private int dp(int v){return Math.round(v*activity.getResources().getDisplayMetrics().density);}
    void show(String initial,String snapshot,boolean useDb){
        LinearLayout panel=new LinearLayout(activity);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(16),dp(4),dp(16),dp(8));
        input=new EditText(activity);input.setHint("Enter house number and street");input.setSingleLine(true);input.setTextSize(22);input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);panel.addView(input,new LinearLayout.LayoutParams(-1,-2));
        status=new TextView(activity);status.setTextSize(15);status.setPadding(dp(4),dp(4),dp(4),dp(4));panel.addView(status);
        results=new LinearLayout(activity);results.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(false);scroll.addView(results);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        dialog=new AlertDialog.Builder(activity).setTitle("Add Delivery").setView(panel)
            .setNeutralButton("Paste Location",(d,w)->actions.paste()).setNegativeButton("Cancel",null).create();
        dialog.setOnDismissListener(d->close());dialog.show();
        dialog.getWindow().setLayout(-1,(int)(activity.getResources().getDisplayMetrics().heightPixels*0.88));
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        input.requestFocus();
        input.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){changed();}public void afterTextChanged(Editable e){}});
        loading=useDb;dbStatus=useDb?"Checking optional database…":"OsmAnd only";
        if(useDb)dbWorker.execute(()->{
            DeliverySearchCatalog loaded=null;try{loaded=DeliverySearchCatalog.load(activity,snapshot);}catch(Exception ignored){}
            DeliverySearchCatalog result=loaded;
            handler.post(()->{if(closed)return;loading=false;catalog=result;dbAvailable=result!=null;dbStatus=dbAvailable?"":"OsmAnd only — optional database unavailable";submitLocal(generation,input.getText().toString().trim());render();});
        });
        input.setText(initial==null?"":initial);input.setSelection(input.length());changed();
    }
    void close(){if(closed)return;closed=true;generation++;handler.removeCallbacksAndMessages(null);dbWorker.shutdownNow();osmWorker.shutdownNow();osm.close();}
    private boolean active(int id){return !closed&&!activity.isFinishing()&&!activity.isDestroyed()&&id==generation;}
    private void changed(){
        generation++;if(pending!=null)handler.removeCallbacks(pending);if(localTask!=null)localTask.cancel(true);if(osmTask!=null)osmTask.cancel(true);
        local=Collections.emptyList();osmHits=Collections.emptyList();localBusy=false;osmBusy=false;osmStatus="";render();
        String q=input.getText().toString().trim();int id=generation;
        if(OfflineSearchRules.normalize(q).length()<3)return;
        pending=()->submit(id,q);handler.postDelayed(pending,300);
    }
    private void submit(int id,String q){
        if(!active(id))return;submitLocal(id,q);osmBusy=true;render();
        osmTask=osmWorker.submit(()->{
            List<DeliverySearchResults.Hit> found=Collections.emptyList();String warning="";
            try{found=osm.search(q,lat,lon);}catch(InterruptedException e){return;}catch(Exception e){warning="OsmAnd unavailable";}
            final List<DeliverySearchResults.Hit> copy=found;final String message=warning;
            handler.post(()->{if(active(id)){osmBusy=false;osmHits=copy;osmStatus=message;render();}});
        });
    }
    private void submitLocal(int id,String q){
        if(!active(id)||catalog==null||OfflineSearchRules.normalize(q).length()<3)return;
        if(localTask!=null)localTask.cancel(true);localBusy=true;DeliverySearchCatalog c=catalog;
        localTask=dbWorker.submit(()->{
            List<DeliverySearchResults.Hit> hits=localHits(c,q,lat,lon);
            handler.post(()->{if(active(id)){localBusy=false;local=hits;render();}});
        });
    }
    private void render(){
        if(closed||results==null)return;results.removeAllViews();String q=input.getText().toString().trim();
        List<DeliverySearchResults.Hit> all=DeliverySearchResults.combine(local,osmHits,q);
        String msg=OfflineSearchRules.normalize(q).length()<3?"Enter at least 3 characters":loading||localBusy||osmBusy?"Searching…":all.isEmpty()?"No matching addresses":"Tap an address";
        if(!dbStatus.isEmpty())msg+=" • "+dbStatus;if(!osmStatus.isEmpty())msg+=" • "+osmStatus;status.setText(msg);
        for(DeliverySearchResults.Hit h:all){
            int color=h.source==DeliverySearchResults.KNOWN?0xFF006432:h.source==DeliverySearchResults.MASSGIS?0xFF905400:0xFF245C91;
            LinearLayout row=new LinearLayout(activity);row.setOrientation(LinearLayout.VERTICAL);row.setPadding(dp(12),dp(8),dp(12),dp(8));row.setMinimumHeight(dp(62));
            android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();bg.setColor(0xFFF1F3F4);bg.setCornerRadius(dp(6));bg.setStroke(dp(1),0xFFD1D6DB);row.setBackground(bg);
            TextView address=new TextView(activity);address.setText(h.address);address.setTextColor(Color.BLACK);address.setTextSize(21);address.setTypeface(null,android.graphics.Typeface.BOLD);row.addView(address);
            TextView detail=new TextView(activity);detail.setText(h.badge()+"  •  "+String.format(Locale.US,"%.1f mi",h.miles));detail.setTextColor(color);detail.setTextSize(16);row.addView(detail);
            if(h.streetOnly){TextView warning=new TextView(activity);warning.setText("House number not confirmed");warning.setTextColor(0xFF905400);row.addView(warning);}
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(6);results.addView(row,lp);
            row.setContentDescription(h.address+", "+detail.getText());row.setOnClickListener(v->{String current=input.getText().toString();dialog.dismiss();actions.selected(h,current);});
        }
    }
    static List<DeliverySearchResults.Hit> localHits(DeliverySearchCatalog c,String q,double lat,double lon){
        List<DeliverySearchResults.Hit> result=new ArrayList<>();
        for(List<OfflineSearchRules.Entry> entries:Arrays.asList(c.known,c.gis))
            for(OfflineSearchRules.Hit h:OfflineSearchRules.search(entries,q,lat,lon,entries==c.known?15:20))
                result.add(new DeliverySearchResults.Hit(h.entry.source,h.entry.address,h.entry.lat,h.entry.lon,h.miles,false));
        return result;
    }
}
