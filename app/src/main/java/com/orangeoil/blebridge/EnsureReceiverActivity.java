package com.orangeoil.blebridge;

import android.app.Activity;
import android.content.*;
import android.os.*;
import android.view.View;
import android.widget.Toast;

/** Authenticated, short-lived visible entry point for Android foreground-service launch restrictions. */
public final class EnsureReceiverActivity extends Activity {
    static final String ENSURE="com.orangeoil.blebridge.ENSURE_RECEIVER";
    static final String RESULT="com.orangeoil.blebridge.RECEIVER_STATUS";
    private final Handler h=new Handler(Looper.getMainLooper());
    private boolean started;
    static void reply(Context c,String id,String code,String detail) {
        if(id==null)id="";
        if(id.length()>80)id=id.substring(0,80);
        Intent i=new Intent(RESULT).setPackage("net.dinglisch.android.taskerm")
            .putExtra("bridge_request_id",id).putExtra("bridge_status",code).putExtra("bridge_detail",detail);
        c.sendBroadcast(i);
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        setContentView(new View(this));
    }
    @Override protected void onResume(){
        super.onResume();
        if(started)return;
        started=true;
        // Let the Activity become visible before starting a foreground service.
        h.postDelayed(this::ensure,150);
    }
    private void ensure(){
        if(isFinishing()||isDestroyed())return;
        Intent incoming=getIntent();
        String id=incoming.getStringExtra("request_id");
        if(id==null)id="";
        android.content.SharedPreferences p=getSharedPreferences(BleService.PREF,MODE_PRIVATE);
        String saved=p.getString("local","");
        if(!ENSURE.equals(incoming.getAction())||saved.isEmpty()||!Protocol.tokenMatches(saved,incoming.getStringExtra("auth"))){
            Toast.makeText(this,"BLE receiver authorization failed",Toast.LENGTH_SHORT).show();
            finish();return;
        }
        if(!"receive".equals(p.getString("role",""))){
            reply(this,id,"ERROR","Configure and start the tablet receiver manually once");
            finish();return;
        }
        try{
            Protocol.decodeKey(p.getString("pair",""));
            Intent i=new Intent(this,BleService.class).putExtra("mode","receive")
                   .putExtra("coded",p.getBoolean("coded",true)).putExtra("ensure",true).putExtra("request_id",id);
            startForegroundService(i);
        }catch(Exception e){
            reply(this,id,"ERROR","Unable to start receiver: "+e.getClass().getSimpleName());
        }
        // No navigation, no destination data, no normal Bridge UI.
        h.postDelayed(this::finish,250);
    }
    @Override protected void onDestroy(){h.removeCallbacksAndMessages(null);super.onDestroy();}
}
