OIL ROUTE IMPORT TEST v0.3 — isolated Android automatic-open experiment
Production Oil Route and its route/database storage are NOT modified.
Existing manual VIEW, SEND, file picker, ZIP checks and duplicate detection
are unchanged.

INSTALL: Install v0.3. The CI debug signing key may differ from v0.2.
If update fails, uninstall ONLY Oil Route Import Test, reinstall v0.3,
and re-grant notification access. Do not uninstall the production apps.
If Android asks which app to open .oilroute, select the diagnostic.
Generic MIME default associations may affect unrelated attachments.

TEST
1. Open Download notification test; grant Notification access, enable
   Capture download notifications. Check GRANTED / CONNECTED.
2. Clear log and set Auto open completed Gmail downloads (test) ON.
   The switch is initially OFF, expires after 10 minutes, and resets if
   the app process dies or capture/connection stops.
3. Open Gmail, use a new .oilroute filename and tap its download arrow.
   Wait up to 30 seconds. Do NOT tap the resulting notification yet.
4. If Android presents an app chooser, select Oil Route Import Test,
   noting that manual selection was needed. If importer opens without
   selection, note that. Wait for import PASS/FAIL.
5. Return to Download notification test and copy the notification report.
   It should include AUTO OPEN REQUEST, SEND RETURNED, MATCHED VIEW,
   and IMPORT PASS/FAIL if the handoff succeeded. A send returning
   normally does NOT prove Android launched the activity.
6. If no import opens, wait 30 seconds for NO VIEW HANDOFF and copy the
   log. Then tap the notification manually as the known fallback.
7. Switch auto open OFF and capture OFF when finished; revoke notification
   access and clear log if no longer testing.

Eligible only on API 31+ with immutable Gmail-created activity
PendingIntent, exact Gmail completed-download channel
^nc_~_z_attachment_completed_downloads, .oilroute or .oildb title,
and non-ongoing, non-summary, completed progress. Other notifications
are never executed. No action intents or modified/fill-in intents.
Android may still block the legitimate PendingIntent launch. No retries.
Same notification key/title is not reattempted within the test window.
One in-flight attempt at a time; attempts cannot install production data.
Only public PendingIntent metadata and the authorized private test
import report are logged locally. Correlation by filename and timing
does not independently prove the origin; don't tap manually during test.
No internet, broad storage permissions or download directory monitoring.
