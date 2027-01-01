package com.orangeoil.blediagnostic;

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
    private EditText code;
    private Switch coded;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        public void run() { update(); handler.postDelayed(this,500); }
    };
    private static final int BG=0xfff1f5f9, INK=0xff162438, MUTED=0xff496076, GREEN=0xff087b64;
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(null,android.graphics.Typeface.BOLD);return t;
    }
    private Button button(LinearLayout l,String title,Runnable action){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextSize(16);b.setOnClickListener(v->action.run());
        l.addView(b,new LinearLayout.LayoutParams(-1,dp(52)));return b;
    }
    private void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(n)));}
    public void onCreate(Bundle saved){
        super.onCreate(saved);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(20),dp(20),dp(20));scroll.addView(root);setContentView(scroll);
        root.addView(text("BLE Diagnostic",28,INK,true));root.addView(text("v0.1.0  •  No Wi-Fi or navigation changes",14,MUTED,false));gap(root,14);
        capability=text("Checking Bluetooth…",15,INK,false);root.addView(capability);gap(root,10);
        button(root,"Grant Bluetooth / notification permissions",()->permissions());
        root.addView(text("Matching test code (both devices)",14,MUTED,true));
        code=new EditText(this);code.setSingleLine(true);code.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);code.setText(getPreferences(0).getString("code","1234"));code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)});root.addView(code);
        coded=new Switch(this);coded.setText("Long range (Coded PHY) — experimental");coded.setTextColor(INK);coded.setTextSize(16);root.addView(coded);
        gap(root,10);
        root.addView(text("Tablet · Receiver",19,INK,true));
        button(root,"Start receiver",()->start("receive"));
        root.addView(text("Pixel · Sender",19,INK,true));
        button(root,"Send one test (retry for 5 min)",()->start("send"));
        button(root,"Repeat test every 10 seconds",()->start("repeat"));
        button(root,"Stop test / receiver",()->{ stopService(new Intent(this,BleService.class)); });
        gap(root,12);root.addView(text("Current status",18,INK,true));
        status=text("",16,GREEN,true);status.setPadding(0,dp(6),0,dp(6));root.addView(status);
        root.addView(text("Test log (latest first)",18,INK,true));
        log=text("",13,INK,false);log.setTypeface(android.graphics.Typeface.MONOSPACE);log.setTextIsSelectable(true);root.addView(log);
        button(root,"Share diagnostic log",()->{
            String data=BleService.readLog(this);
            Intent i=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,data);
            startActivity(Intent.createChooser(i,"Share BLE diagnostic"));
        });
        button(root,"Clear log (stop test first)",()->{
            if(BleService.running){Toast.makeText(this,"Stop the active test first",Toast.LENGTH_SHORT).show();return;}
            BleService.clearLog(this);update();
        });
        root.addView(text("Use only while parked. Tests transmit a synthetic destination, never start navigation. Matching codes separate nearby test units; they are not authentication.",13,MUTED,false));
    }
    private ArrayList<String> missing(){
        ArrayList<String> p=new ArrayList<>();
        for(String s:new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.BLUETOOTH_ADVERTISE})
            if(checkSelfPermission(s)!=PackageManager.PERMISSION_GRANTED)p.add(s);
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)p.add(Manifest.permission.POST_NOTIFICATIONS);
        return p;
    }
    private boolean bleAllowed(){return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)==PackageManager.PERMISSION_GRANTED;}
    private void permissions(){ArrayList<String> p=missing();if(!p.isEmpty())requestPermissions(p.toArray(new String[0]),10);else Toast.makeText(this,"Permissions granted",Toast.LENGTH_SHORT).show();}
    private void start(String mode){
        if(!bleAllowed()){permissions();Toast.makeText(this,"Grant permissions then tap Start again",Toast.LENGTH_LONG).show();return;}
        if(BleService.running){Toast.makeText(this,"Stop the current test first",Toast.LENGTH_SHORT).show();return;}
        BluetoothManager manager=getSystemService(BluetoothManager.class);
        BluetoothAdapter a=manager==null?null:manager.getAdapter();
        if(a==null||!a.isEnabled()){Toast.makeText(this,"Turn on Bluetooth in Android settings",Toast.LENGTH_LONG).show();return;}
        String c=code.getText().toString().trim();if(c.length()<4){code.setError("Enter 4–6 digits on both devices");return;}
        getPreferences(0).edit().putString("code",c).apply();
        if(coded.isChecked()&&(!a.isLeCodedPhySupported()||!a.isLeExtendedAdvertisingSupported())){Toast.makeText(this,"Coded PHY / extended advertising unsupported here",Toast.LENGTH_LONG).show();return;}
        Intent command=new Intent(this,BleService.class).putExtra("mode",mode).putExtra("code",c).putExtra("coded",coded.isChecked());
        try{startForegroundService(command);}catch(Exception e){Toast.makeText(this,"Could not start: "+e,Toast.LENGTH_LONG).show();}
    }
    private void update(){
        try{
            BluetoothManager m=getSystemService(BluetoothManager.class);BluetoothAdapter a=m==null?null:m.getAdapter();
            if(!bleAllowed())capability.setText("Nearby devices permission required");
            else if(a==null)capability.setText("No Bluetooth adapter available");
            else if(!a.isEnabled())capability.setText("Bluetooth OFF — turn it on first");
            else capability.setText(Build.MANUFACTURER+" "+Build.MODEL+" · Android "+Build.VERSION.RELEASE+"\nBLE advertising: "+(a.getBluetoothLeAdvertiser()!=null?"available":"unavailable")+"  ·  Coded PHY: "+(a.isLeCodedPhySupported()?"YES":"NO")+"\nExtended advertising: "+(a.isLeExtendedAdvertisingSupported()?"YES":"NO"));
        }catch(Exception e){capability.setText("Bluetooth check: "+e.getMessage());}
        status.setText(BleService.status);log.setText(BleService.latestLog(this));
    }
    @Override protected void onResume(){super.onResume();handler.post(refresh);}
    @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
}
