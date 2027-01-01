# BLE Route Bridge 0.2.0 — independent road pilot

Install the same APK on Pixel and intended truck tablet. This app does not replace Ticket Review, Oil Route, Tasker, the meter, or hotspot communication. Keep diagnostic v0.1.0 installed if desired, but stop its receiver/sender before starting the bridge.

## Setup (parked)
1. On both devices enable Bluetooth, open BLE Route Bridge, grant Nearby devices and notification permissions. On tablet Generate pairing key once. Copy the random 32-hex key privately to the Pixel's pairing field. Do not share or post the key or Tasker token. Both apps store the key privately with backups disabled. Choose the same radio mode on both; Long range defaults ON because both test devices supported Coded PHY. Standard mode remains a selectable alternative.
2. Tablet: Start tablet receiver. Confirm "Receiver ready". Oil Route 1.4.50 must already be installed with working navigation/overlay settings. Do not update or reinstall Oil Route for this pilot.
3. Pixel: Arm Pixel sender. It runs a foreground service without active scanning until a destination is queued. Keep both services armed while making deliveries. Android may stop a service; if status is stopped, reopen and start again. If battery optimization causes a real failure, review settings then.
4. Before integrating Tasker, perform a manual real destination test while parked: paste a valid known Oil Route destination in the exact format address¥latitude,longitude, tap Send manual destination and confirm. Tablet should open Oil Route and navigate to the chosen destination. Pixel vibrates for authenticated receiver handoff acknowledgment. ACK means Oil Route's receiver broadcast was dispatched; it is NOT proof that Android launched Oil Route or OsmAnd. Inspect the tablet. Cancel or stop nav from existing Oil Route controls as normal.
5. Walk out and return with phone screen off in rear pocket, then repeat with normal truck door position. Do not operate while driving.

## Tasker interface (sender must already be armed)
- Send Intent to Broadcast Receiver:
  Action: com.orangeoil.blebridge.QUEUE
  Package: com.orangeoil.blebridge
  Extra: destination:<complete existing destination variable>
  Extra: auth:<private local authorization token from Copy Tasker authorization token on Pixel>
  Leave component/class blank. No Activity, service, or Java Code action is needed.
- Cancel pending destination before switching to Wi-Fi: same package and token, action com.orangeoil.blebridge.CANCEL. Alternatively open bridge and use Cancel pending destination or Stop bridge.
- Do not run parallel Bluetooth and HTTP for same ticket. Preserve existing Wi-Fi task/settings/profile; use mutually exclusive transport selection. Confirm current sender export before editing any established Tasker tasks.
- New destination supersedes old pending destination. Attempts continue for five minutes or until valid ACK; no scan when idle. If no ACK, inspect the truck tablet before resorting to Wi-Fi; delivery could have occurred but acknowledgment lost. A manually initiated backup can otherwise navigate again.
- Receiver directly invokes existing Oil Route broadcast com.routeviewer.maplibre.NAVIGATE, explicit ExternalNavigationReceiver, extra destination. No new truck Tasker profile is required for this direct pilot. If Android blocks a background Activity start, report logs and use existing tablet Tasker handoff instead.

## Engineering
AES-GCM authenticated encryption, random per-request nonce/UUID, HMAC acknowledgment bound to encrypted bytes, private local command token, secret-derived BLE service UUID. Packet fragments retain the proven default BLE 20-byte write size. Timestamp validity uses device wall clock (auto time recommended); local timing is monotonic. Receiver retains recent handoff IDs on disk, skips acknowledged duplicates; interrupted handoff reservation is treated as uncertain (no false acknowledgment). Logs exclude destinations and secrets. This is a pilot: Android navigation launch and screen-off range require on-device testing. No Internet permission and no automatic fallback; Wi-Fi backup must be selected manually. The debug-signed pilot may require reinstall for a future build if signing identity changes.
