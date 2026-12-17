# Physical Two-Phone Offline Test Guide (`docs/testing/PHYSICAL_TWO_PHONE_TEST.md`)

> **Honesty & Scope Notice:** This guide documents the physical two-phone regression tests for `S2` / `S5` using the **offline `demo` build (`com.cybercodezilla.lastpulse.demo`)** and **synthetic test data exclusively**. No live AWS backend, AWS credentials, or internet access are required. Do **not** mark any physical test as `PASS` until both phones have actually executed the procedure and artifacts are captured.

---

## 1. Prerequisites & Environment

- **Android Devices (2 physical phones: Phone A / Creator and Phone B / Companion)**:
  - **OS Version**: Android 10 (`API 29`, `minSdk`) or newer (recommended Android 12–15; `targetSdk = 35`).
  - **Google Play services**: Installed and up to date (required for Google Nearby Connections `play-services-nearby:19.5.1` using `P2P_POINT_TO_POINT`). Emulator/AOSP images without Play services cannot pair via Nearby Connections.
  - **Radios**: Functional Bluetooth and Wi-Fi (including Wi-Fi Direct / P2P) on both phones.
- **Workstation Tools**:
  - `adb` from Android SDK `platform-tools` (`$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe`).
  - Built demo APK from this repository:
    `android/app/build/outputs/apk/demo/debug/app-demo-debug.apk`
    *(Build via `.\gradlew.bat :app:assembleDemoDebug --max-workers=2 --no-daemon` inside `android/` if not present.)*
- **Synthetic Data Rule**:
  - Use only clearly synthetic mission names, checkpoints, notes, and contacts (for example, `"Synthetic Timberline Loop"`, `"Synthetic North Trailhead"`, `"CP1 - Timber Bridge"`, `"Synthetic Contact +000-555-0199"`). Never enter real home addresses, credentials, passcodes, or medical information.

---

## 2. Enabling USB Debugging & Targeting Two Phones via `adb`

1. On **both Phone A and Phone B**:
   - Open **Settings → About phone → Build number** (on Xiaomi/MIUI tap **OS version / MIUI version**) **7 times** until Developer options are enabled.
   - Open **Settings → System → Developer options** and enable **USB debugging**.
2. Connect both phones via USB cables and tap **Allow USB debugging** (optionally check *Always allow from this computer*) on each screen.
3. Verify both serial numbers appear cleanly in PowerShell:
   ```powershell
   $ADB = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
   & $ADB devices -l
   ```
   Example output:
   ```text
   List of devices attached
   SERIAL_A               device product:... model:Pixel_6a transport_id:1
   SERIAL_B               device product:... model:Galaxy_A54 transport_id:2
   ```
4. Save each serial into PowerShell variables for the rest of the session:
   ```powershell
   $PHONE_A = "<SERIAL_A>"
   $PHONE_B = "<SERIAL_B>"
   ```

---

## 3. Safe Installation of the Demo APK

The `demo` flavor uses `applicationId = "com.cybercodezilla.lastpulse.demo"` (`LASTPULSE (Demo)`), keeping its SQLite database, Tink keyset files, and Nearby endpoints completely separate from the `production` app (`com.cybercodezilla.lastpulse`).

```powershell
$APK = "android\app\build\outputs\apk\demo\debug\app-demo-debug.apk"
& $ADB -s $PHONE_A install -r $APK
& $ADB -s $PHONE_B install -r $APK
```

Confirm both phones show `Success` and verify the installed package:
```powershell
& $ADB -s $PHONE_A shell pm list packages com.cybercodezilla.lastpulse.demo
& $ADB -s $PHONE_B shell pm list packages com.cybercodezilla.lastpulse.demo
```

---

## 4. Permission Requirements

From [AndroidManifest.xml](../../android/app/src/main/AndroidManifest.xml), Nearby Connections (`P2P_POINT_TO_POINT`) and foreground mission sync require runtime grants depending on OS version:

- **Android 13+ (API 33+)**: `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, `NEARBY_WIFI_DEVICES`, `POST_NOTIFICATIONS` (`neverForLocation` flag means no GPS location prompt is required on API 33+).
- **Android 12 (API 31–32)**: `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, `ACCESS_FINE_LOCATION` (and Wi-Fi permissions `ACCESS_WIFI_STATE` / `CHANGE_WIFI_STATE`).
- **Android 10–11 (API 29–30)**: `ACCESS_FINE_LOCATION` (`BLUETOOTH` / `BLUETOOTH_ADMIN` are normal install-time permissions).

In the app:
- Launch `LASTPULSE (Demo)` on both devices, open pairing, and tap **`Grant Nearby Permissions`**, then tap **Allow** on the system sheets.
- *(Negative check)*: If you want to verify graceful denial (`local-only mode`), deny permissions once and confirm creating and reading local missions continues working without crashing; then re-enable permissions via App Info or `Grant Nearby Permissions` before running Sections 5–13.

---

## 5. Offline Radio Setup (Zero Internet)

To prove true offline continuity:
1. On **both Phone A and Phone B**, turn **OFF Mobile Data** and **disconnect/forget any Wi-Fi internet router** (or enable **Airplane Mode** first, then toggle **Wi-Fi = ON** and **Bluetooth = ON** manually).
2. Confirm a browser or ping fails (no internet), while **Bluetooth** and **Wi-Fi** quick tiles remain **ON**. *(Nearby Connections uses Wi-Fi Direct / BLE / Bluetooth radios directly peer-to-peer.)*

---

## 6. Test Matrix Overview (Execute in Order)

### Test P1 — Creating, Joining & Encrypted Route Transfer
1. **Phone A (Creator / Host)**:
   - On Welcome, tap **`Create Mission (Offline)`**.
   - Fill synthetic details:
     - Mission Alias: `Synthetic Alpine Loop`
     - Meeting / Return Point: `Synthetic North Trailhead`
     - Checkpoints: `CP1 - Timber Bridge`, `CP2 - Saddle cairn`
     - Retention Window: `2 day(s)`
     - Leave cloud backup/consent disabled.
   - Tap **`Save & Pair Nearby Peer`**.
   - Confirm **`Share prior mission history with joining member (default off)`** starts unchecked; for P1 you may leave it checked or unchecked, then tap **`Start Hosting Nearby (P2P_POINT_TO_POINT)`**.
2. **Phone B (Joiner)**:
   - On Welcome, tap **`Join Nearby Mission`** (or from Peers tap **`Search for Nearby Host`**).
3. **Human Verification & Encrypted Handshake**:
   - Confirm both phones display the **identical 4-digit pairing code**.
   - Tap **`Codes Match`** on **both Phone A and Phone B**.
   - On Phone A, inspect **`Approve Peer Identity & Lock Roster?`**, verify Phone B's alias and key prefix, and tap **`Enroll & Send Route`**.
4. **Signed Durable Receipt Verification**:
   - Phone A automatically sends `ROSTER`, awaits signed `ROSTER_ACK`, pushes encrypted `ROUTE_REVISION` envelope, and commits Phone B's ECDSA-signed `PeerReceiptV1`.
   - Tap **`Go to Mission Home`** on Phone A → verify status banner turns **green** (`1 verified peer copy (rev 1)`).
   - Tap **`Verify copy`** → confirm Phone B shows `Verified` at rev `1`, `Online`, with a valid contact timestamp.
   - On Phone B, tap **`Open route`** → confirm `"Synthetic Alpine Loop"`, `"Synthetic North Trailhead"`, and checkpoints match Phone A exactly.

### Test P2 — History Sharing Off vs On (`R03`)
1. **Part A (`shareHistory = false`, Default)**:
   - Create a fresh offline mission on **Phone A**: initial rev 1 Meeting Point = `"Synthetic Private Draft"`.
   - Tap **`Edit Route Card (New Revision)`** and save rev 2 Meeting Point = `"Synthetic Public Gate"`.
   - Open **`Check-In`**, post `"SYNTHETIC_PRIVATE_CHECKIN"`, and wait until saved.
   - Open **`Peers / Pair`**, ensure **`Share prior mission history with joining member (default off)`** is **UNCHECKED**, and tap **`Start Hosting Nearby (P2P_POINT_TO_POINT)`**.
   - Pair and enroll **Phone B** (`Codes Match` → `Enroll & Send Route`).
   - **Expected**: On Phone B, **`Open route`** displays **`"Synthetic Public Gate"`** only; **`Check-In`** list is **empty**; `"Synthetic Private Draft"` and `"SYNTHETIC_PRIVATE_CHECKIN"` are **not** visible anywhere on Phone B.
2. **Part B (`shareHistory = true`)**:
   - Repeat with a new synthetic mission and check **`Share prior mission history with joining member (default off)`** BEFORE tapping **`Start Hosting Nearby (P2P_POINT_TO_POINT)`**.
   - **Expected**: Phone B receives the full prior route history and check-in note.

### Test P3 — Disconnecting, Failed Transfer, and Retry Recovery (`R05`)
1. From an enrolled two-phone mission (Phone A & B paired):
   - Toggle **Bluetooth = OFF** and **Wi-Fi = OFF** on **Phone B** (simulating sudden drop/range loss).
   - On **Phone A**, tap **`Verify copy`** → verify Phone B drops out of online state (no false fresh contact).
   - On **Phone A**, tap **`Edit Route Card (New Revision)`** and save rev 3 (`"Synthetic Gate Three"`).
   - **Expected on Phone A**: Status banner turns **amber** (`Latest revision awaiting peer backup` / pending outbox queued) — Phone A **does not** falsely report Phone B has rev 3.
2. Turn **Wi-Fi = ON** and **Bluetooth = ON** on **Phone B**, place phones within 2 meters, and tap **`Reconcile & Flush Peer Outbox Now`** on Phone A (or wait for the automatic retry pump).
   - **Expected**: Phones re-authenticate with existing enrolled roster, retry delivers rev 3, Phone A commits Phone B's receipt for rev 3, and banner returns to **green** verified.

### Test P4 — Simulated Battery & Cold Stress (`S3`, Synthetic Harness Only)
1. On **Phone A**, open **`Cold / Device`**.
2. Tap **`Run Synthetic Cold Trace`** (available only in `demo` builds).
   - **Expected**: Amber synthetic banner appears (`DEMO SYNTHETIC TRACE — NOT LIVE HARDWARE`), state updates from the deterministic §9.5 / §10.3 synthetic profile, and **`Roles`** displays the `RANK_POLICY_2` advisory recommendation (subject to probe/dwell telemetry rules).
3. Tap **`Reset Live`** to restore real Android `BatteryManager` readings (`isSynthetic = false`).

### Test P5 — Original Phone Shutdown, Surviving Phone Offline Retrieval & App Restart (`S2`)
1. Confirm **Phone A** shows green verified copy for `"Synthetic Gate Three"` on **Phone B**.
2. **Power OFF Phone A completely** (hold Power button → **Power off**; wait until screen and charging/boot LEDs are off).
3. On **Phone B**, enable **Airplane Mode** (Wi-Fi OFF and Bluetooth OFF — zero radios active).
4. On **Phone B**, tap **`Open route`**:
   - **Expected**: `"Synthetic Gate Three"` and all checkpoints load cleanly with zero network and Phone A powered down.
5. Test **App Restart & Room DB Persistence**:
   ```powershell
   & $ADB -s $PHONE_B shell am force-stop com.cybercodezilla.lastpulse.demo
   & $ADB -s $PHONE_B shell monkey -p com.cybercodezilla.lastpulse.demo -c android.intent.category.LAUNCHER 1
   ```
   - **Expected**: Reopening `LASTPULSE (Demo)` on Phone B immediately shows the persisted mission in the active mission list and opens `"Synthetic Gate Three"` cleanly from Room DB (`v2`).

### Test P6 — Connected Instrumentation Suite (`connectedDemoDebugAndroidTest`)
While both or one phone is connected (and after P1–P5):
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
Push-Location android
.\gradlew.bat :app:connectedDemoDebugAndroidTest --max-workers=2 --no-daemon
.\gradlew.bat --stop
Pop-Location
```
This runs [RoomPersistenceTest.kt](../../android/app/src/androidTest/kotlin/com/cybercodezilla/lastpulse/RoomPersistenceTest.kt) against live SQLite / Android Keystore on physical hardware.

---

## 7. Screen Recording & Evidence Collection

> Record with synthetic missions only. Keep personal notifications silenced (`Do Not Disturb` ON) and never expose device identifiers, accounts, or private notes. Save raw recordings locally outside tracked git paths unless specifically curating the final redacted proof media.

1. Record Phone A or Phone B screen during tests (`max 180s` per `screenrecord` invocation):
   ```powershell
   & $ADB -s $PHONE_A shell screenrecord --time-limit 180 /sdcard/Download/lp_phoneA_pair.mp4
   # Run another in a second terminal for Phone B if recording simultaneously:
   & $ADB -s $PHONE_B shell screenrecord --time-limit 180 /sdcard/Download/lp_phoneB_survive.mp4
   ```
2. Pull recordings and clear device temp files:
   ```powershell
   New-Item -ItemType Directory -Force -Path ".private\hardware-capture" | Out-Null
   & $ADB -s $PHONE_A pull /sdcard/Download/lp_phoneA_pair.mp4 .private\hardware-capture\
   & $ADB -s $PHONE_B pull /sdcard/Download/lp_phoneB_survive.mp4 .private\hardware-capture\
   & $ADB -s $PHONE_A shell rm /sdcard/Download/lp_phoneA_pair.mp4
   & $ADB -s $PHONE_B shell rm /sdcard/Download/lp_phoneB_survive.mp4
   ```
3. Capture filtered app logcat (verify zero private data before sharing):
   ```powershell
   & $ADB -s $PHONE_A logcat -d -t 500 > .private\hardware-capture\phoneA_logcat.txt
   & $ADB -s $PHONE_B logcat -d -t 500 > .private\hardware-capture\phoneB_logcat.txt
   ```
4. Check `docs/evidence/usability-and-a11y.md` and update `docs/evidence/manual-tests.json` **only for items genuinely observed on hardware**, then re-run:
   ```powershell
   .\gradlew.bat :app:testDemoDebugUnitTest :app:testProductionDebugUnitTest --max-workers=2 --no-daemon # (from android\)
   python scripts/build_trace_and_manifest.py --code-sha <NEW_C_SHA>
   python scripts/verify_handoff.py
   ```

---

## 8. Troubleshooting

| Symptom | Likely Cause | Fix |
|---|---|---|
| `error: more than one device/emulator` | Missing `-s <SERIAL>` when both phones are plugged in | Always pass `-s $PHONE_A` or `-s $PHONE_B` to every `adb` command |
| `Search for Nearby Host` hangs / no prompt | Bluetooth or Wi-Fi radio OFF, or Location Services OFF on Android 10–12 | Enable Wi-Fi, Bluetooth, and (for Android ≤12) system Location toggle; confirm `Grant Nearby Permissions` shows granted |
| Connection fails immediately after `Codes Match` | OEM battery/background restriction or stale Play Services Nearby cache | Disable battery optimization for `LASTPULSE (Demo)`, toggle Airplane Mode off/on (keeping Wi-Fi/BT on), tap `Stop` / restart pairing |
| Phone A keeps old revision green after edit | Look closer: banner turns amber on new local revision until Phone B signs the new hash | Open `Verify copy` on Phone A and tap `Reconcile & Flush Peer Outbox Now` |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Leftover differently signed build on device | Uninstall prior demo package first (`& $ADB -s $PHONE_A uninstall com.cybercodezilla.lastpulse.demo`) then reinstall |
| `adb` shows `unauthorized` | USB RSA key prompt timed out or declined on phone | Unplug/replug USB cable, toggle USB debugging OFF → ON, tap **Always allow from this computer** |

