# BLE Diagnostic v0.1.0

Isolated Android Bluetooth test (Android 12 or newer). No internet permission, no route data, no actual navigation, no changes to Tasker, Oil Route or Ticket Review. Synthetic payload sent with write responses, verified application-level receipt ACK, retry and duplicate counting protection.

## Initial test
1. Install the SAME APK on the phone and truck tablet (not an update to any existing app).
2. Enable Bluetooth, grant Nearby devices and (recommended) notification permission. Use the same 4–6 digit test code on both. Code is a discovery filter, NOT security.
3. Keep Long range OFF on both for the baseline. Tablet: Start receiver. Wait for Receiver ready.
4. Pixel: Send one test. Wait for ACK and vibration. Compare both logs. If the tablet does not advertise or the phone doesn't find it, share both logs.
5. Parked: walk away until out of range; press Send one test while out of range, turn screen off, return to cab; observe vibration. Queue timeout 5 minutes. Receiver stays active until stopped. Do not force-stop or disable Bluetooth while testing.
6. Repeat test every 10 seconds sends one new message after each ACK, automatically retries the current message for up to five minutes, and stops on expiration. Stop explicitly when finished.
7. Compare Standard and Long range by stopping both, setting Long range ON on both if both report Coded PHY and extended advertising supported, and repeating. Actual link PHY is logged if Android reports it; Coded advertising alone is not proof of a Coded data link.
8. Share both logs (chronological text). Initial detection wait includes all time out of range and retry time; detection-to-ACK describes successful attempt. Results use local monotonic clock; timestamps use device wall clock. No synchronization between devices is needed.
9. Negative controls: stop receiver, queue phone message, confirm no ACK (then stop or restart receiver); change tablet test code and confirm no cross-code ACK. Hotspot may stay enabled throughout BLE tests, and can also be switched off for a comparison. No changes required to meter.

This is a diagnostic, not a production navigation or authenticated transport. Public BLE test service accepts only a fixed synthetic payload. Test with a single sender and receiver, use a distinct code for additional pairs. Android foreground-service operation and physical radio performance require real-device verification. Receiver runs until user stops it; sender runs only during a pending or repeated test. Android may still suspend/terminate services; do not interpret expiry or missing log as successful receipt.
