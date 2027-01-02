package com.orangeoil.importtest;

import android.app.Notification;
import android.app.PendingIntent;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.LinkedHashMap;
import java.util.Map;

public final class DownloadNotificationListener extends NotificationListenerService {
    @Override public void onListenerConnected() {
        super.onListenerConnected();
        NotificationJournal.connected = true;
        NotificationJournal.append(this,"Notification listener connected");
    }
    @Override public void onListenerDisconnected() {
        NotificationJournal.connected = false;
        if(AutoOpenProbe.armed()) AutoOpenProbe.setArmed(this,false);
        NotificationJournal.append(this,"Notification listener disconnected");
        super.onListenerDisconnected();
    }
    @Override public void onDestroy() {
        NotificationJournal.connected = false;
        if(AutoOpenProbe.armed()) AutoOpenProbe.setArmed(this,false);
        super.onDestroy();
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        if (!NotificationJournal.enabled(this) || sbn == null) return;
        String pkg = sbn.getPackageName();
        if (!NotificationFilter.candidateSource(pkg)) return;
        try {
            Notification n = sbn.getNotification();
            if (n == null) return;
            Bundle e = n.extras;
            Map<String, CharSequence> fields = new LinkedHashMap<>();
            if (e != null) {
                fields.put("Title", e.getCharSequence(Notification.EXTRA_TITLE));
                fields.put("Text", e.getCharSequence(Notification.EXTRA_TEXT));
                fields.put("Big text", e.getCharSequence(Notification.EXTRA_BIG_TEXT));
                fields.put("Subtext", e.getCharSequence(Notification.EXTRA_SUB_TEXT));
                fields.put("Info text", e.getCharSequence(Notification.EXTRA_INFO_TEXT));
                CharSequence[] lines = e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
                if (lines != null) for (int i=0; i<Math.min(lines.length,20); i++) fields.put("Line " + (i+1), lines[i]);
            }
            boolean matched = false;
            for (CharSequence value : fields.values()) if (NotificationFilter.hasPackageName(value)) { matched=true; break; }
            // Gmail without a recognized route filename may contain personal mail. Skip it.
            // For system download providers, keep metadata only on unmatched notifications
            // to distinguish a missing filename from a listener that never received the event.
            if (!matched && !NotificationFilter.systemDownloader(pkg)) return;
            StringBuilder out = new StringBuilder();
            out.append(matched ? "ROUTE/DATABASE FILENAME MATCH" : "DOWNLOAD SOURCE — metadata only; no route/database filename matched")
                .append("\nSource: ").append(pkg)
                .append("\nNotification ID: ").append(sbn.getId())
                .append("\nChannel: ").append(NotificationFilter.limited(n.getChannelId()))
                .append("\nCategory: ").append(n.category)
                .append("\nOngoing: ").append(sbn.isOngoing())
                .append("\nGroup summary: ").append((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0);
            if (e != null) out.append("\nProgress: ").append(e.getInt(Notification.EXTRA_PROGRESS,-1))
                .append("/").append(e.getInt(Notification.EXTRA_PROGRESS_MAX,-1))
                .append("; indeterminate: ").append(e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE,false));
            // Store only fields with a package extension match; never store unrelated notification text.
            if (matched) {
                for (Map.Entry<String,CharSequence> field : fields.entrySet()) {
                    if (NotificationFilter.hasPackageName(field.getValue()) || NotificationFilter.isDownloadStatus(field.getValue()))
                        out.append("\n").append(field.getKey()).append(": ").append(NotificationFilter.limited(field.getValue()));
                }
            }
            // Inspect public metadata. Only the explicitly armed, narrowly filtered
            // automatic-open experiment may send the original PendingIntent.
            appendIntent(out, "Content PendingIntent", n.contentIntent);
            out.append("\nAction count: ").append(n.actions == null ? 0 : n.actions.length);
            if (n.actions != null) for (int i=0; i<Math.min(n.actions.length,8); i++) {
                Notification.Action a=n.actions[i];
                if (a != null) appendIntent(out,"Action " + (i+1) + " PendingIntent",a.actionIntent);
            }
            NotificationJournal.append(this,out.toString());
            if (matched && AutoOpenProbe.armed()) {
                PendingIntent pi=n.contentIntent;
                String title=fields.get("Title") == null ? null : fields.get("Title").toString();
                if (Build.VERSION.SDK_INT >= 31 && pi != null && AutoOpenRules.eligible(
                        pkg,n.getChannelId(),title,sbn.isOngoing(),
                        (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0,
                        e != null && e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE,false),
                        e == null ? -1 : e.getInt(Notification.EXTRA_PROGRESS,-1),
                        e == null ? -1 : e.getInt(Notification.EXTRA_PROGRESS_MAX,-1),
                        pi.getCreatorPackage(),pi.isActivity(),pi.isImmutable())) {
                    AutoOpenProbe.consider(this,sbn.getKey(),title,pi);
                } else {
                    NotificationJournal.append(this,"AUTO OPEN NOT ELIGIBLE: exact completed-channel/title/intent checks did not all pass");
                }
            }
        } catch (RuntimeException ex) {
            NotificationJournal.append(this,"Diagnostic error for " + pkg + ": " + ex.getClass().getSimpleName());
        }
    }

    private static void appendIntent(StringBuilder out,String label, PendingIntent pi) {
        out.append("\n").append(label).append(": ");
        if (pi == null) { out.append("NONE"); return; }
        out.append("PRESENT; creator=").append(pi.getCreatorPackage());
        if (Build.VERSION.SDK_INT >= 31) {
            out.append("; type=").append(pi.isActivity() ? "activity" : pi.isBroadcast() ? "broadcast" : pi.isService() ? "service" : pi.isForegroundService() ? "foreground service" : "other")
               .append("; immutable=").append(pi.isImmutable());
        }
    }
}
