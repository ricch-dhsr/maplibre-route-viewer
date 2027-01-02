package com.orangeoil.importtest;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.graphics.Color;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private TextView status, report;
    private Button pick;
    private int generation;
    private static final int PICK = 42;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16); root.setPadding(p,p,p,p);
        root.setBackgroundColor(Color.rgb(246,248,250));
        TextView title = new TextView(this);
        title.setText("Oil Route Import Test 0.3"); title.setTextSize(25);
        title.setTextColor(Color.rgb(24,43,62)); root.addView(title);
        status = new TextView(this); status.setTextSize(18); status.setPadding(0,p,0,p); root.addView(status);
        pick = new Button(this); pick.setText("Choose test file");
        pick.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, PICK);
        });
        root.addView(pick);
        Button copy = new Button(this); copy.setText("Copy report");
        copy.setOnClickListener(v -> {
            ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Import test",report.getText()));
            Toast.makeText(this,"Report copied",Toast.LENGTH_SHORT).show();
        });
        root.addView(copy);
        Button notifications = new Button(this); notifications.setText("Download notification test");
        notifications.setOnClickListener(v -> startActivity(new Intent(this, NotificationTestActivity.class)));
        root.addView(notifications);
        ScrollView scroll = new ScrollView(this);
        report = new TextView(this); report.setTextSize(15); report.setTextIsSelectable(true); report.setPadding(0,p,0,p);
        scroll.addView(report); root.addView(scroll, new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        status.setText("Waiting for attachment");
        report.setText("Email the sample files to yourself. Tap an attachment or use Share > Oil Route Import Test.\n\nThe test imports only to its own private storage.");
        if (state != null && state.containsKey("report")) {
            status.setText(state.getString("status")); report.setText(state.getString("report"));
        } else {
            String last = getPreferences(MODE_PRIVATE).getString("last_report", null);
            if(last != null) { report.setText(last); status.setText("Previous test report"); }
        }
        accept(getIntent());
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out); out.putString("status", status.getText().toString()); out.putString("report", report.getText().toString());
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); accept(i); }
    private int dp(int n) { return (int)(n * getResources().getDisplayMetrics().density + .5f); }
    private void accept(Intent i) {
        if (i == null) return;
        String a = i.getAction();
        if (!Intent.ACTION_VIEW.equals(a) && !Intent.ACTION_SEND.equals(a)) return;
        Uri u = i.getData();
        if (u == null && Intent.ACTION_SEND.equals(a)) {
            Object extra = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (extra instanceof Uri) u = (Uri)extra;
        }
        if (u == null && i.getClipData()!=null && i.getClipData().getItemCount()==1)
            u = i.getClipData().getItemAt(0).getUri();
        receive(u, a, i.getType());
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req,res,data);
        if(req==PICK && res==RESULT_OK && data!=null) receive(data.getData(),"File picker",data.getType());
    }
    private void receive(Uri uri, String action, String intentType) {
        final int id = ++generation;
        status.setTextColor(Color.rgb(144,99,0)); status.setText("Reading attachment…");
        report.setText("Action: " + action + "\nIntent MIME: " + intentType);
        WORK.execute(() -> {
            StringBuilder info = new StringBuilder("Action: ").append(action)
                .append("\nIntent MIME: ").append(intentType).append("\n");
            boolean ok = false;
            String autoAttempt = null;
            File staging = null;
            try {
                if (uri == null) throw new IOException("No attachment URI supplied");
                info.append("URI scheme: ").append(uri.getScheme()).append("\n");
                if (!"content".equals(uri.getScheme()) && !"file".equals(uri.getScheme()))
                    throw new IOException("Unsupported URI scheme");
                String name = null; long advertised = -1;
                try (Cursor c = getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)) {
                    if (c!=null && c.moveToFirst()) {
                        int ni=c.getColumnIndex(OpenableColumns.DISPLAY_NAME), si=c.getColumnIndex(OpenableColumns.SIZE);
                        if(ni>=0 && !c.isNull(ni)) name=c.getString(ni);
                        if(si>=0 && !c.isNull(si)) advertised=c.getLong(si);
                    }
                } catch (Exception ignored) {}
                if (name==null) name=uri.getLastPathSegment();
                if (name==null) name="unknown";
                autoAttempt = AutoOpenProbe.noteView(this,action,name);
                String ext = name.contains(".") ? name.substring(name.lastIndexOf('.')).toLowerCase(Locale.ROOT) : "(unknown)";
                info.append("Original display name: ").append(name).append("\nExtension: ").append(ext)
                    .append("\nProvider MIME: ").append(getContentResolver().getType(uri))
                    .append("\nAdvertised bytes: ").append(advertised).append("\n");
                File imports = new File(getFilesDir(),"test-imports");
                if(!imports.isDirectory() && !imports.mkdirs()) throw new IOException("Cannot create private import directory");
                staging = new File(imports,"pending-"+UUID.randomUUID());
                if(!staging.mkdir()) throw new IOException("Cannot create staging folder");
                File pkg = new File(staging,"attachment.zip");
                String hash = ArchiveProbe.copyAndHash(getContentResolver().openInputStream(uri),pkg);
                info.append("Received bytes: ").append(pkg.length()).append("\nSHA-256: ").append(hash).append("\n");
                File contents = new File(staging,"contents"); if(!contents.mkdir()) throw new IOException("Cannot create extraction folder");
                String listing = ArchiveProbe.extract(pkg,contents);
                info.append("ZIP integrity: PASS\n").append(listing);
                // The test never installs a production route/database. A content hash is only diagnostic deduplication.
                File installed = new File(imports,hash);
                if (installed.isDirectory()) {
                    info.append("Duplicate: YES — identical bytes already saved\n");
                } else {
                    if(!staging.renameTo(installed)) throw new IOException("Private storage commit failed");
                    staging = null;
                    info.append("Duplicate: NO\n");
                }
                info.append("Private storage: PASS\n");
                ok = true;
            } catch(Exception e) {
                info.append("FAILED: ").append(e.getClass().getSimpleName()).append(": ").append(e.getMessage()).append("\n");
            } finally {
                ArchiveProbe.deleteTree(staging);
            }
            final String result = info.toString(); final boolean pass = ok;
            AutoOpenProbe.noteResult(this,autoAttempt,pass,result);
            getPreferences(MODE_PRIVATE).edit().putString("last_report",result).apply();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || id != generation) return;
                status.setTextColor(pass ? Color.rgb(22,113,67):Color.rgb(175,39,39));
                status.setText(pass ? "Import test PASSED" : "Import test FAILED");
                report.setText(result);
            });
        });
    }
}
