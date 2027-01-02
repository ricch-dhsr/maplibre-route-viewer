package com.orangeoil.importtest;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.provider.Settings;
import android.widget.*;

public final class NotificationTestActivity extends Activity {
    private TextView state, report;
    private Switch capture, autoOpen;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override public void run() { update(); ui.postDelayed(this,1000); }
    };
    private boolean syncing;
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(16*getResources().getDisplayMetrics().density+.5f);
        root.setPadding(p,p,p,p);
        root.setBackgroundColor(Color.rgb(246,248,250));
        TextView title = new TextView(this);
        title.setText("Download notification test 0.3"); title.setTextSize(23);
        root.addView(title);
        TextView help=new TextView(this);
        help.setText("Enable capture, then optionally arm automatic opening for 10 minutes. It attempts only completed Gmail .oilroute/.oildb downloads. No production route changes.");
        root.addView(help);
        state=new TextView(this); state.setTextSize(16); state.setPadding(0,p/2,0,p/2); root.addView(state);
        Button settings=new Button(this); settings.setText("Notification access settings");
        settings.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
            catch (ActivityNotFoundException e) { Toast.makeText(this,"Open Android Settings > Notification access manually",Toast.LENGTH_LONG).show(); }
        });
        root.addView(settings);
        capture=new Switch(this); capture.setText("Capture download notifications");
        capture.setChecked(NotificationJournal.enabled(this));
        capture.setOnCheckedChangeListener((v,checked)->{
            if(syncing) return;
            if(!checked && AutoOpenProbe.armed()) AutoOpenProbe.setArmed(this,false);
            NotificationJournal.setEnabled(this,checked);
            if(checked) NotificationJournal.append(this,"Capture enabled; listener connected: "+NotificationJournal.connected);
            update();
        });
        root.addView(capture);
        autoOpen=new Switch(this); autoOpen.setText("Auto open completed Gmail downloads (test)");
        autoOpen.setOnCheckedChangeListener((v,checked)->{
            if(syncing) return;
            if(checked && (!NotificationJournal.enabled(this) || !NotificationJournal.connected)) {
                Toast.makeText(this,"Enable capture and notification access first",Toast.LENGTH_LONG).show();
                update(); return;
            }
            AutoOpenProbe.setArmed(this,checked);
            update();
        });
        root.addView(autoOpen);
        LinearLayout buttons = new LinearLayout(this);
        Button copy=new Button(this); copy.setText("Copy notification report");
        copy.setOnClickListener(v->{
            update();
            ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Download notification test",report.getText()));
            Toast.makeText(this,"Notification report copied",Toast.LENGTH_SHORT).show();
        });
        Button clear=new Button(this); clear.setText("Clear log");
        clear.setOnClickListener(v->{NotificationJournal.clear(this); update();});
        buttons.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        buttons.addView(clear,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(buttons);
        ScrollView scroll=new ScrollView(this);
        report=new TextView(this); report.setTextIsSelectable(true); report.setTextSize(14);
        scroll.addView(report); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
    }
    @Override protected void onResume() { super.onResume(); ui.removeCallbacks(refresh); refresh.run(); }
    @Override protected void onPause() { ui.removeCallbacks(refresh); super.onPause(); }
    private void update() {
        NotificationManager nm=getSystemService(NotificationManager.class);
        ComponentName listener=new ComponentName(this,DownloadNotificationListener.class);
        boolean granted;
        if (Build.VERSION.SDK_INT >= 27) granted=nm != null && nm.isNotificationListenerAccessGranted(listener);
        else {
            String raw=Settings.Secure.getString(getContentResolver(),"enabled_notification_listeners");
            granted=false;
            if(raw != null) for (String item : raw.split(":"))
                if(listener.equals(ComponentName.unflattenFromString(item))) { granted=true; break; }
        }
        boolean enabled=NotificationJournal.enabled(this);
        syncing=true;
        capture.setChecked(enabled);
        autoOpen.setChecked(AutoOpenProbe.armed());
        autoOpen.setEnabled(granted && enabled && NotificationJournal.connected);
        syncing=false;
        String s="Access: "+(granted?"GRANTED":"NOT GRANTED")+" | Listener: "+(NotificationJournal.connected?"CONNECTED":"DISCONNECTED")+" | Capture: "+(enabled?"ON":"OFF");
        s+="\nAuto open: "+(AutoOpenProbe.armed()?"ARMED (10-minute session)":"OFF")+" | Pending test: "+(AutoOpenProbe.waiting()?"YES":"NO");
        state.setText(s);
        String log=NotificationJournal.get(this);
        String data="Oil Route notification diagnostic 0.3\nDevice: "+Build.MANUFACTURER+" "+Build.MODEL+"\nAndroid: "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+")\n"+s+"\n"+(log.isEmpty()?"\nNo events recorded.":log);
        if (!data.contentEquals(report.getText())) report.setText(data);
    }
}
