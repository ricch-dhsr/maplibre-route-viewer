package com.routeviewer.maplibre;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;
import org.json.JSONObject;

public class ExternalNavigationReceiver extends BroadcastReceiver {
    static JSONObject parseDestination(String value) throws Exception {
        if(value==null)throw new IllegalArgumentException("Missing destination");
        int split=value.lastIndexOf('¥');
        if(split<=0)throw new IllegalArgumentException("Missing address separator");
        String address=value.substring(0,split).trim();
        String[] coords=value.substring(split+1).trim().split(",",-1);
        if(address.isEmpty()||coords.length!=2)throw new IllegalArgumentException("Invalid destination");
        double lat=Double.parseDouble(coords[0].trim()),lon=Double.parseDouble(coords[1].trim());
        if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)throw new IllegalArgumentException("Invalid coordinates");
        return new JSONObject().put("address",address).put("lat",lat).put("lon",lon);
    }
    @Override public void onReceive(Context context,Intent intent){
        if(!"com.routeviewer.maplibre.NAVIGATE".equals(intent.getAction()))return;
        try{
            String destination=intent.getStringExtra("destination");
            parseDestination(destination);
            Intent open=new Intent(context,MainActivity.class);
            open.setAction("com.routeviewer.maplibre.NAVIGATE");
            open.putExtra("destination",destination);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
            context.startActivity(open);
        }catch(Exception e){android.util.Log.w("OilRoute","External navigation request failed",e);Toast.makeText(context,"Oil Route: invalid destination or unable to open app",Toast.LENGTH_LONG).show();}
    }
}
