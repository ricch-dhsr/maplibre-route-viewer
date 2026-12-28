package com.routeviewer.maplibre;
import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.util.Log;
import android.os.Bundle;
import android.widget.*;
import org.json.*;
import org.maplibre.android.MapLibre;
import org.maplibre.android.maps.*;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.style.layers.*;
import org.maplibre.android.style.sources.GeoJsonSource;
import org.maplibre.geojson.*;
import java.util.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

public class CustomPickerActivity extends Activity {
 private static final String STYLE_URL="https://tiles.openfreemap.org/styles/liberty";
 private MapView mapView;
 private LatLng selected;
 private Button use;
 private TextView status;
 private JSONArray points;
 private boolean ready=false;
 private boolean accepted=false;
 private static final String TAG="RoutePicker";
 @Override public void onCreate(Bundle state){
  super.onCreate(state);
  setResult(RESULT_CANCELED);
  try { points=new JSONArray(getIntent().getStringExtra("points")); if(points.length()==0) throw new Exception(); }
  catch(Exception e){Log.w(TAG,"CREATE rejected: missing or invalid points");finish();return;}
  Log.i(TAG,"CREATE points="+points.length()+" hasTicket="+getIntent().hasExtra("ticket_uri"));
  MapLibre.getInstance(this);
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);
  status=new TextView(this);status.setPadding(12,8,12,8);status.setText(getIntent().getStringExtra("address")+" — Long press to select");
  root.addView(status);
  mapView=new MapView(this);root.addView(mapView,new LinearLayout.LayoutParams(-1,0,1));
  LinearLayout buttons=new LinearLayout(this);
  Button cancel=new Button(this);cancel.setText("Cancel");cancel.setOnClickListener(v->{Log.i(TAG,"CANCEL button");finish();});
  use=new Button(this);use.setText("Use location");use.setEnabled(false);
  use.setOnClickListener(v->{if(selected!=null&&ready){accepted=true;Log.i(TAG,"USE_LOCATION returning result");setResult(RESULT_OK,new Intent().putExtra("lat",selected.getLatitude()).putExtra("lon",selected.getLongitude()).putExtra("request_id",getIntent().getStringExtra("request_id")));finish();}});
  Button ticket=new Button(this);ticket.setText("View Ticket");ticket.setOnClickListener(v->showTicket());if(getIntent().hasExtra("ticket_uri"))buttons.addView(ticket,new LinearLayout.LayoutParams(0,-2,1));buttons.addView(cancel,new LinearLayout.LayoutParams(0,-2,1));buttons.addView(use,new LinearLayout.LayoutParams(0,-2,1));root.addView(buttons);setContentView(root);
  mapView.onCreate(state);
  mapView.getMapAsync(map->{
   JSONObject first=points.optJSONObject(0);
   map.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(first.optDouble("lat"),first.optDouble("lon")),18));
   map.getUiSettings().setTiltGesturesEnabled(false);map.getUiSettings().setRotateGesturesEnabled(false);map.setMaxPitchPreference(0);
   String pinned=offlineStyleJson();
   map.setStyle(pinned==null?new Style.Builder().fromUri(STYLE_URL):new Style.Builder().fromJson(pinned),style->{
    for(Layer layer:style.getLayers())if(layer instanceof FillExtrusionLayer){
     FillExtrusionLayer e=(FillExtrusionLayer)layer;FillLayer flat=new FillLayer("picker-flat-"+e.getId(),e.getSourceId());
     if(e.getSourceLayer()!=null)flat.setSourceLayer(e.getSourceLayer());if(e.getFilter()!=null)flat.setFilter(e.getFilter());
     flat.setProperties(PropertyFactory.fillColor("#D6D5D2"),PropertyFactory.fillOpacity(.9f));style.addLayerBelow(flat,e.getId());e.setProperties(PropertyFactory.visibility("none"));
    }
    for(int i=0;i<points.length();i++){JSONObject p=points.optJSONObject(i);if(p==null)continue;double lat=p.optDouble("lat"),lon=p.optDouble("lon");if(!Double.isFinite(lat)||!Double.isFinite(lon))continue;
     String id="picker-point-"+i;style.addSource(new GeoJsonSource(id,Feature.fromGeometry(Point.fromLngLat(lon,lat))));
     String color=p.optString("color","#3276df");if(!color.matches("#[0-9a-fA-F]{6}"))color="#3276df";
     style.addLayer(new CircleLayer(id,id).withProperties(PropertyFactory.circleRadius(8f),PropertyFactory.circleColor(color),PropertyFactory.circleStrokeColor("#ffffff"),PropertyFactory.circleStrokeWidth(2f)));
    }
    GeoJsonSource sel=new GeoJsonSource("picker-selected",FeatureCollection.fromFeatures(new Feature[0]));style.addSource(sel);
    style.addLayer(new CircleLayer("picker-selected","picker-selected").withProperties(PropertyFactory.circleRadius(10f),PropertyFactory.circleColor("#df4040"),PropertyFactory.circleStrokeColor("#ffffff"),PropertyFactory.circleStrokeWidth(3f)));
    ready=true;
    Log.i(TAG,"MAP_READY");
    map.addOnMapLongClickListener(point->{selected=point;sel.setGeoJson(Feature.fromGeometry(Point.fromLngLat(point.getLongitude(),point.getLatitude())));status.setText(String.format(Locale.US,"Selected: %.6f, %.6f",point.getLatitude(),point.getLongitude()));use.setEnabled(true);return true;});
   });
  });
 }
 private void showTicket(){
  String raw=getIntent().getStringExtra("ticket_uri");
  if(raw==null || !raw.startsWith("content://")){Log.w(TAG,"TICKET unavailable");Toast.makeText(this,"Original ticket unavailable",Toast.LENGTH_LONG).show();return;}
  final android.net.Uri uri=android.net.Uri.parse(raw);
  new Thread(()->{
   android.graphics.Bitmap bitmap=null;
   try {
    android.graphics.BitmapFactory.Options opts=new android.graphics.BitmapFactory.Options();
    opts.inJustDecodeBounds=true;
    try(java.io.InputStream in=getContentResolver().openInputStream(uri)){android.graphics.BitmapFactory.decodeStream(in,null,opts);}
    if(opts.outWidth<=0 || opts.outHeight<=0)throw new java.io.IOException("Invalid image");
    opts.inSampleSize=1;
    while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>2400)opts.inSampleSize*=2;
    opts.inJustDecodeBounds=false;
    try(java.io.InputStream in=getContentResolver().openInputStream(uri)){bitmap=android.graphics.BitmapFactory.decodeStream(in,null,opts);}
   }catch(Exception e){}
   final android.graphics.Bitmap photo=bitmap;
   runOnUiThread(()->{
    if(isFinishing()||isDestroyed()){if(photo!=null)photo.recycle();return;}
    if(photo==null){Log.w(TAG,"TICKET open failed");Toast.makeText(this,"Original ticket cannot be opened",Toast.LENGTH_LONG).show();return;}
    ImageView view=new ImageView(this);view.setAdjustViewBounds(true);view.setImageBitmap(photo);
    android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(getIntent().getStringExtra("address")).setView(view).setPositiveButton("Back to map",null).create();
    dialog.setOnDismissListener(d->{view.setImageDrawable(null);photo.recycle();});dialog.show();
   });
  }).start();
 }
 @Override protected void onStart(){super.onStart();if(mapView!=null)mapView.onStart();}
 @Override protected void onResume(){super.onResume();if(mapView!=null)mapView.onResume();}
 @Override protected void onPause(){if(mapView!=null)mapView.onPause();super.onPause();}
 @Override protected void onStop(){if(mapView!=null)mapView.onStop();super.onStop();}
 @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);Log.i(TAG,"CONFIG keyboard="+config.keyboard+" keyboardHidden="+config.keyboardHidden+" hardKeyboardHidden="+config.hardKeyboardHidden);}
 @Override protected void onDestroy(){Log.i(TAG,"DESTROY finishing="+isFinishing()+" accepted="+accepted);if(mapView!=null)mapView.onDestroy();super.onDestroy();}
 @Override public void onLowMemory(){super.onLowMemory();if(mapView!=null)mapView.onLowMemory();}
 @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);if(mapView!=null)mapView.onSaveInstanceState(b);}
    private String offlineStyleJson() {
        java.io.File file = new java.io.File(getFilesDir(),"mbgl-offline.db");
        if(!file.exists()) return null;
        try(android.database.sqlite.SQLiteDatabase db=android.database.sqlite.SQLiteDatabase.openDatabase(file.getAbsolutePath(),null,android.database.sqlite.SQLiteDatabase.OPEN_READONLY|android.database.sqlite.SQLiteDatabase.NO_LOCALIZED_COLLATORS)){
            String template;
            try(android.database.Cursor cur=db.rawQuery("SELECT t.url_template,COUNT(*) AS n FROM region_tiles rt JOIN tiles t ON t.id=rt.tile_id WHERE t.url_template LIKE 'https://tiles.openfreemap.org/%' AND t.url_template LIKE '%.pbf' AND length(t.data)>0 GROUP BY t.url_template ORDER BY n DESC LIMIT 1",null)){
                if(!cur.moveToFirst()) {return null;}
                template=cur.getString(0);
                
            }
            JSONObject json=readCachedJson(db,STYLE_URL);
            JSONObject source=json.getJSONObject("sources").getJSONObject("openmaptiles");
            String sourceUrl=template.contains("/backup_planet/")?"https://tiles.openfreemap.org/backup_planet":"https://tiles.openfreemap.org/planet";
            // Inline the exact template to avoid a mutable TileJSON redirect.
            // Copy source metadata only if the cached TileJSON matches this template.
            int maxZoom=14;
            int minZoom=0;
            try{
                JSONObject tileJson=readCachedJson(db,sourceUrl);
                JSONArray urls=tileJson.optJSONArray("tiles");
                if(urls!=null && template.equals(urls.optString(0))){
                    maxZoom=tileJson.optInt("maxzoom",14);
                    minZoom=tileJson.optInt("minzoom",0);
                    if(tileJson.has("attribution"))source.put("attribution",tileJson.get("attribution"));
                    if(tileJson.has("bounds"))source.put("bounds",tileJson.get("bounds"));
                    if(tileJson.has("scheme"))source.put("scheme",tileJson.get("scheme"));
                }
            }catch(Exception e){}
            source.remove("url");
            source.put("tiles",new JSONArray().put(template));
            source.put("minzoom",minZoom);
            source.put("maxzoom",maxZoom);
            
            return json.toString();
        }catch(Exception e){return null;}
    }
    private JSONObject readCachedJson(android.database.sqlite.SQLiteDatabase db,String url) throws Exception {
        try(android.database.Cursor cur=db.rawQuery("SELECT data,compressed FROM resources WHERE url=?",new String[]{url})){
            if(!cur.moveToFirst() || cur.isNull(0))throw new java.io.IOException("Missing cached resource "+url);
            byte[] bytes=cur.getBlob(0);
            if(cur.getInt(1)!=0){
                try(java.io.InputStream in=new java.util.zip.InflaterInputStream(new java.io.ByteArrayInputStream(bytes)); ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buf=new byte[4096];int n;
                    while((n=in.read(buf))!=-1){if(out.size()+n>4000000)throw new java.io.IOException("Cached JSON too large");out.write(buf,0,n);}
                    bytes=out.toByteArray();
                }
            }
            return new JSONObject(new String(bytes,StandardCharsets.UTF_8));
        }
    }


}
