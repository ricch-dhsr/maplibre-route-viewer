package com.orangeoil.blebridge;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

public class MainActivity extends Activity {
    private TextView capability,status,log;
    private EditText key,destination,timeout;
    private TextView savedTimeout;
    private Switch coded;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable refresh=new Runnable(){public void run(){update();handler.postDelayed(this,500);}};
    private static final int BG=0xfff1f5f9,INK=0xff162438,MUTED=0xff496076,GREEN=0xff087b64;
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(null,android.graphics.Typeface.BOLD);return t;
    }
    private Button button(LinearLayout l,String title,Runnable action){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextSize(16);b.setOnClickListener(v->action.run());
        l.addView(b,new LinearLayout.LayoutParams(-1,dp(52)));return b;
    }
    private void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(n)));}
    private android.content.SharedPreferences prefs(){return getSharedPreferences(BleService.PREF,MODE_PRIVATE);}
    private String localToken(){String t=prefs().getString("local","");if(t.isEmpty()){t=Protocol.newKey();prefs().edit().putString("local",t).commit();}return t;}
    private void copy(String label,String value){
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(label,value));Toast.makeText(this,label+" copied — keep private",Toast.LENGTH_SHORT).show();
    }
    public void onCreate(Bundle saved){
        super.onCreate(saved);localToken();
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(20),dp(20),dp(20));scroll.addView(root);setContentView(scroll);
        root.addView(text("BLE Route Bridge",28,INK,true));root.addView(text("v0.2.2  •  Adjustable sender timeout",14,MUTED,false));
        gap(root,12);capability=text("Checking Bluetooth…",15,INK,false);root.addView(capability);
        button(root,"Grant Bluetooth / notification permissions",()->permissions());gap(root,8);
        root.addView(text("Pairing key",18,INK,true));
        root.addView(text("Generate once on the tablet; copy the same key to the phone. Keep it private.",14,MUTED,false));
        key=new EditText(this);key.setSingleLine(true);key.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        key.setText(prefs().getString("pair",""));key.setHint("32 character key");key.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});root.addView(key);
        button(root,"Generate pairing key (tablet)",()->{
            if(BleService.running){toast("Stop bridge before changing the key");return;}
            String k=Protocol.newKey();key.setText(k);prefs().edit().putString("pair",k).commit();
        });
        button(root,"Copy pairing key",()->{try{String k=key.getText().toString().trim();Protocol.decodeKey(k);copy("Pairing key",k);}catch(Exception e){toast("Generate or paste a valid pairing key");}});
        coded=new Switch(this);coded.setText("Long range (Coded PHY)");coded.setTextColor(INK);coded.setTextSize(16);coded.setChecked(prefs().getBoolean("coded",true));root.addView(coded);
        gap(root,10);root.addView(text("Truck tablet · Receiver",19,INK,true));
        button(root,"Start tablet receiver",()->start("receive"));
        root.addView(text("Phone · Sender",19,INK,true));
        button(root,"Arm phone sender",()->start("send"));
        button(root,"Copy Tasker authorization token",()->copy("Tasker token",localToken()));
        gap(root,8);root.addView(text("Sender timeout (minutes)",16,INK,true));
        timeout=new EditText(this);timeout.setSingleLine(true);timeout.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        timeout.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(3)});
        timeout.setText(String.valueOf(BleService.configuredTimeout(prefs())));timeout.setHint("1–120");root.addView(timeout);
        savedTimeout=text(timeoutLabel(),14,MUTED,false);root.addView(savedTimeout);
        button(root,"Save timeout",()->saveTimeout());
        root.addView(text("Manual destination test",16,INK,true));
        destination=new EditText(this);destination.setHint("Street address¥latitude,longitude");destination.setInputType(android.text.InputType.TYPE_CLASS_TEXT);destination.setSingleLine(true);root.addView(destination);
        button(root,"Send manual destination",()->{
            if(!isSender()){toast("Arm sender first");return;}
            try{
                String d=Protocol.destination(destination.getText().toString());
                new AlertDialog.Builder(this).setTitle("Send to truck?").setMessage("This will request real navigation in Oil Route. Make sure the truck is parked.").setNegativeButton("Cancel",null).setPositiveButton("Send",(x,y)->command(BleService.QUEUE,d)).show();
            }catch(Exception e){toast("Enter address¥latitude,longitude");}
        });
        button(root,"Cancel pending destination (keep sender armed)",()->{if(isSender())command(BleService.CANCEL,null);else toast("Sender not armed");});
        button(root,"Stop bridge",()->{prefs().edit().putBoolean("receiver_wanted",false).commit();stopService(new Intent(this,BleService.class));});
        gap(root,12);root.addView(text("Current status",18,INK,true));
        status=text("",16,GREEN,true);status.setPadding(0,dp(6),0,dp(6));root.addView(status);
        root.addView(text("Pilot log (latest first)",18,INK,true));
        log=text("",13,INK,false);log.setTypeface(android.graphics.Typeface.MONOSPACE);log.setTextIsSelectable(true);root.addView(log);
        button(root,"Share log",()->startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,BleService.readLog(this)),"Share BLE bridge log")));
        button(root,"Clear log (stop bridge first)",()->{if(BleService.running){toast("Stop bridge first");return;}BleService.clearLog(this);update();});
        root.addView(text("ACK means the authenticated destination was handed off to Oil Route, not that navigation has been observed. Verify the destination on the tablet. Cancel pending BLE before using the Wi-Fi backup. No real destination is written in this log.",13,MUTED,false));
    }
    private String timeoutLabel(){return "Saved: "+BleService.configuredTimeout(prefs())+" min · applies to the next destination";}
    private void saveTimeout(){
        int minutes;
        try{minutes=Integer.parseInt(timeout.getText().toString().trim());}
        catch(NumberFormatException e){timeout.setError("Enter a whole number from 1 to 120");return;}
        if(!Protocol.validTimeout(minutes)){timeout.setError("Enter a whole number from 1 to 120");return;}
        if(!prefs().edit().putInt("timeout_minutes",minutes).commit()){toast("Could not save timeout");return;}
        timeout.setError(null);timeout.setText(String.valueOf(minutes));savedTimeout.setText(timeoutLabel());toast("Timeout saved for next destination");
    }
    private boolean isSender(){return BleService.running&&"send".equals(BleService.currentMode);}
    private void command(String action,String value){
        Intent i=new Intent(action).setPackage(getPackageName()).putExtra("auth",localToken());if(value!=null)i.putExtra("destination",value);sendBroadcast(i);
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private ArrayList<String> missing(){
        ArrayList<String> p=new ArrayList<>();
        for(String s:new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.BLUETOOTH_ADVERTISE})if(checkSelfPermission(s)!=PackageManager.PERMISSION_GRANTED)p.add(s);
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)p.add(Manifest.permission.POST_NOTIFICATIONS);
        return p;
    }
    private boolean bleAllowed(){return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)==PackageManager.PERMISSION_GRANTED;}
    private void permissions(){ArrayList<String> p=missing();if(!p.isEmpty())requestPermissions(p.toArray(new String[0]),10);else toast("Permissions granted");}
    private void start(String role){
        if(!bleAllowed()){permissions();toast("Grant permissions then tap Start again");return;}
        if(BleService.running){toast("Stop the current bridge first");return;}
        BluetoothManager m=getSystemService(BluetoothManager.class);BluetoothAdapter a=m==null?null:m.getAdapter();
        if(a==null||!a.isEnabled()){toast("Turn on Bluetooth in Android settings");return;}
        String k=key.getText().toString().trim();try{Protocol.decodeKey(k);}catch(Exception e){key.setError("Generate or enter matching key");return;}
        if(coded.isChecked()&&(!a.isLeCodedPhySupported()||!a.isLeExtendedAdvertisingSupported())){toast("Coded PHY / extended advertising unavailable; turn Long range off on both");return;}
        prefs().edit().putString("pair",k).putBoolean("coded",coded.isChecked()).commit();
        if("receive".equals(role)){
            try{getPackageManager().getReceiverInfo(new ComponentName("com.routeviewer.maplibre","com.routeviewer.maplibre.ExternalNavigationReceiver"),0);}
            catch(Exception e){toast("Oil Route navigation receiver not installed on this device");return;}
        }
        prefs().edit().putString("role",role).putBoolean("receiver_wanted","receive".equals(role)).commit();
        try{startForegroundService(new Intent(this,BleService.class).putExtra("mode",role).putExtra("coded",coded.isChecked()));}catch(Exception e){toast("Could not start bridge: "+e.getClass().getSimpleName());}
    }
    private void update(){
        try{
            BluetoothManager m=getSystemService(BluetoothManager.class);BluetoothAdapter a=m==null?null:m.getAdapter();
            if(!bleAllowed())capability.setText("Nearby devices permission required");
            else if(a==null)capability.setText("No Bluetooth adapter available");
            else if(!a.isEnabled())capability.setText("Bluetooth OFF");
            else capability.setText(Build.MANUFACTURER+" "+Build.MODEL+" · Android "+Build.VERSION.RELEASE+"\nBLE advertising: "+(a.getBluetoothLeAdvertiser()!=null?"available":"unavailable")+" · Coded PHY: "+(a.isLeCodedPhySupported()?"YES":"NO")+"\nExtended advertising: "+(a.isLeExtendedAdvertisingSupported()?"YES":"NO"));
        }catch(Exception e){capability.setText("Bluetooth check: "+e.getClass().getSimpleName());}
        status.setText(BleService.status);log.setText(BleService.latestLog(this));
    }
    @Override protected void onResume(){super.onResume();handler.post(refresh);}
    @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
}
