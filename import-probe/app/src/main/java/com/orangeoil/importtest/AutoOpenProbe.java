package com.orangeoil.importtest;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Test only: opt-in, time limited, no retries, no access to unseen attachment data. */
final class AutoOpenProbe {
    private static final long ARM_MS = 10 * 60_000L;
    private static final long HANDOFF_MS = 30_000L;
    private static final long FINISH_MS = 120_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<String,Long> attempted = new LinkedHashMap<>();
    private static long armedUntil = 0;
    private static Attempt pending;
    private static final class Attempt {
        final String id = UUID.randomUUID().toString().substring(0,8);
        final String filename;
        final long started = SystemClock.elapsedRealtime();
        boolean received;
        Attempt(String filename) { this.filename = filename; }
    }

    static synchronized boolean armed() {
        return armedUntil > SystemClock.elapsedRealtime();
    }
    static synchronized boolean waiting() { return pending != null; }
    static synchronized void setArmed(Context context, boolean value) {
        armedUntil = value ? SystemClock.elapsedRealtime()+ARM_MS : 0;
        NotificationJournal.append(context,value
            ? "AUTO OPEN ARMED for 10 minutes; exact Gmail completed-download channel; no retries"
            : "AUTO OPEN DISARMED; no new automatic opens");
    }
    static synchronized void consider(Context context, String eventKey, String filename, PendingIntent pi) {
        if(!armed() || !NotificationJournal.enabled(context)) return;
        Context app = context.getApplicationContext();
        long now=SystemClock.elapsedRealtime();
        attempted.entrySet().removeIf(entry -> now - entry.getValue() >= ARM_MS);
        String key=eventKey+"\n"+filename;
        if(attempted.containsKey(key)) {
            NotificationJournal.append(app,"AUTO OPEN SKIPPED: already attempted this notification");
            return;
        }
        if(pending!=null) {
            NotificationJournal.append(app,"AUTO OPEN SKIPPED: another test is awaiting handoff/result");
            return;
        }
        // Bound retained dedup keys and mark before sending. Never retry a failed send.
        if(attempted.size()>=128) {
            setArmed(app,false);
            NotificationJournal.append(app,"AUTO OPEN SKIPPED: test attempt limit reached");
            return;
        }
        attempted.put(key,now);
        Attempt a=new Attempt(filename);
        pending=a;
        NotificationJournal.append(app,"AUTO OPEN REQUEST "+a.id+"\nExpected filename: "+filename);
        try {
            Bundle options=null;
            if(Build.VERSION.SDK_INT>=34) {
                ActivityOptions ao=ActivityOptions.makeBasic();
                ao.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                options=ao.toBundle();
            } else if(Build.VERSION.SDK_INT>=33) {
                ActivityOptions ao=ActivityOptions.makeBasic();
                ao.setPendingIntentBackgroundActivityLaunchAllowed(true);
                options=ao.toBundle();
            }
            // Send only the verified original, immutable Gmail activity PendingIntent.
            // No fill-in intent, no attempts to change target or bypass OS restrictions.
            pi.send(app,0,null,null,null,null,options);
            NotificationJournal.append(app,"AUTO OPEN SEND RETURNED "+a.id+
                " — waiting for ACTION_VIEW; return does not prove activity launch");
            MAIN.postDelayed(()->handoffTimeout(app,a),HANDOFF_MS);
            MAIN.postDelayed(()->finishTimeout(app,a),FINISH_MS);
        } catch(PendingIntent.CanceledException | RuntimeException e) {
            pending=null;
            NotificationJournal.append(app,"AUTO OPEN SEND FAILED "+a.id+": "+e.getClass().getSimpleName()+"; no retry");
        }
    }
    private static synchronized void handoffTimeout(Context app,Attempt a) {
        if(pending==a && !a.received) {
            pending=null;
            NotificationJournal.append(app,"AUTO OPEN NO VIEW HANDOFF "+a.id+
                " within 30 seconds; Android may have blocked launch or chooser may be waiting. Use manual notification tap.");
        }
    }
    private static synchronized void finishTimeout(Context app,Attempt a) {
        if(pending==a) {
            pending=null;
            NotificationJournal.append(app,"AUTO OPEN NO IMPORT RESULT "+a.id+" within 120 seconds; no retry");
        }
    }
    static synchronized String noteView(Context c,String action,String actual) {
        if(!"android.intent.action.VIEW".equals(action) || pending==null || pending.received) return null;
        Attempt a=pending;
        if(SystemClock.elapsedRealtime()-a.started>HANDOFF_MS) return null;
        if(!AutoOpenRules.sameAttachment(a.filename,actual)) {
            NotificationJournal.append(c,"AUTO OPEN VIEW filename did not match pending test "+a.id);
            return null;
        }
        a.received=true;
        NotificationJournal.append(c,"AUTO OPEN MATCHED VIEW "+a.id+"\nReceived filename: "+actual+
            "\nTiming/name correlation only; avoid manual taps during test");
        return a.id;
    }
    static synchronized void noteResult(Context c,String id,boolean pass,String detail) {
        if(id==null) return;
        NotificationJournal.append(c,"AUTO OPEN IMPORT "+(pass?"PASS ":"FAIL ")+id+"\n"+detail);
        if(pending!=null && id.equals(pending.id)) pending=null;
    }
}
