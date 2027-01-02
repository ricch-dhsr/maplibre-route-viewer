OIL ROUTE IMPORT TEST v0.2 -- isolated Android diagnostic
Existing v0.1 manual import, ACTION_VIEW, ACTION_SEND, ZIP checks and duplicate
detection are unchanged. The production Oil Route app is NOT modified.

INSTALL
Install the v0.2 APK. This CI debug build may use a different signing key
than v0.1. If Android refuses the upgrade, uninstall ONLY Oil Route Import
Test (not Oil Route or Location Manager), then install v0.2. This clears
only test app data and may reset previous default file associations.

NOTIFICATION TEST
1. Open Oil Route Import Test > Download notification test.
2. Tap Notification access settings. Allow Oil Route Download Test.
   If Android blocks sideloaded restricted settings, use App info for
   this test app and Allow restricted settings if available, then retry.
   Notification access permits reading notifications device-wide; capture
   is optional and restricted in code to recognized download providers
   and Gmail. No notification text is retained from unrelated apps.
3. Return to test; turn Capture download notifications ON. Check Access
   GRANTED and Listener CONNECTED. Clear log for a clean test.
4. Go to Gmail, open a fresh .oilroute email and tap its download arrow.
   Wait for notification. Do not tap that notification yet.
5. Return to the diagnostic; Copy notification report and send it back.
   Repeat on Pixel and Samsung. If a notification wasn't matched, report
   the visible notification title and app name separately.
6. Then tap the download notification normally, choose the test app if
   prompted, and verify the previous import behavior still works.
7. Switch capture OFF; revoke Notification access when done if desired.
   Clear log to delete retained diagnostic metadata.

This build does NOT send any PendingIntent, automatically launch an app,
read download files from the background, or install a route/database.
The report lists only matching notification text fields, download-provider
metadata (including unmatched events), and exposed pending-intent metadata.
Logs are bounded and local; the app has no network permission. The monitor
is event-driven and Android binds the listener; no polling of Downloads.
There is a UI-only refresh while viewing the diagnostic.

Manual regression: direct Gmail attachment tap, completed download
notification tap, and Choose test file are retained. App still registers
for broad application/* MIME types for diagnostic purposes. Use Just once
if you don't want unrelated generic attachments associated with the test.
Synthetic sample packages are included. Actual route data is not included.
