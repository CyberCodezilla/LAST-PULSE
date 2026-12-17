# Supported Devices & Test Matrix (`docs/supported-devices.md`)

## Target Compatibility

- **OS**: Android 10+ (`minSdk = 29`, `targetSdk = 35`, `compileSdk = 36`)
- **Transport**: Google Play services Nearby Connections (`P2P_POINT_TO_POINT`). Phones without GMS fall back cleanly to local-only route cards.
- **Scope**: Two-phone Android mission is the P0 release target.

## Observed Physical Device Matrix (Sahil Laptop Session — 2026-12-17)

| Slot | Device Model | Android OS | Manufacturer | Nearby / GMS | Status |
|---|---|---|---|---|---|
| Phone A | Pending physical USB connection | — | — | — | Not attached during automated build (`adb devices -l` empty) |
| Phone B | Pending physical USB connection | — | — | — | Not attached during automated build (`adb devices -l` empty) |

> Physical S2/S3/S5 device tests (`T01–T04`, `T22`, `T26`, real camera/screenrecord clips) require connecting two physical Android phones over USB with ADB debugging enabled. Hardware serials are never recorded in tracked files.
