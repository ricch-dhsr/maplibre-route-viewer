OIL ROUTE IMPORT TEST v0.1 -- Android diagnostic only
Install Oil_Route_Import_Test_v0_1.apk alongside your existing app.
Do not uninstall Oil Route. No special permissions are needed.

1. Email Sample_Route.oilroute, Sample_Database.oildb, and Sample_Route.zip
   to your own Gmail account as separate attachments. Synthetic files only.
2. Tap the .oilroute attachment. If offered, choose Oil Route Import Test,
   select Just once, and check the report. Note whether it opened directly.
3. If tapping cannot open it, use the attachment's Share option if provided;
   choose Oil Route Import Test. If unavailable, save and open with the
   test application's Choose test file button. Record each outcome.
4. Repeat with .oildb and .zip. Reopen the exact same .oilroute attachment:
   expect Duplicate: YES. The .zip is intentionally identical to .oilroute,
   so it will also be a duplicate if the first was imported.
5. Send screenshots or use Copy report. An import PASS means bytes were
   read, the ZIP was extracted with integrity checks, and the test folder
   was committed (or was an identical duplicate). This does NOT validate
   a real oil route or install a production database.

The diagnostic registers for application/* MIME types (broad on purpose)
and processes single attachments only. It caps archives at 32 MiB and
128 MiB expanded, stores files only in its private storage and has no network
or broad storage permissions. Uninstall only this diagnostic to remove
test data when finished. Gmail behavior must be tested on real devices.
