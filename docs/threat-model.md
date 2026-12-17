# LASTPULSE Threat Model Summary (`docs/threat-model.md`)

## Cryptographic & Trust Boundaries

- **Device Identity**: Non-exportable Android Keystore ECDSA P-256 key (`lp_device_signing_v1`), identified by lowercase SHA-256 hex of DER SPKI (`deviceKeyId`).
- **Mission Group Confidentiality**: Per-mission Tink AEAD (`AES256_GCM`) keyset wrapped by per-mission Keystore AES-256-GCM key (`lp_wrap_<missionId>`). Roster locks at activation (`ACTIVE`); removing a member requires closing the mission and creating a new mission with fresh keys.
- **Cloud Key Isolation**: Separate 256-bit `backupKey` wrapped under user-held 20-byte Crockford Base32 recovery code (with 2-char SHA-256 checksum). AWS receives ciphertext and operational metadata only; never peer mission keys or signing private keys.
- **Android Backup Exclusion**: `android:allowBackup="false"`, `backup_rules.xml`, and `data_extraction_rules.xml` exclude databases, files, shared preferences, and external caches.

## Honest Residual Risks

- Authorized peers who decrypt shared mission data can copy or screenshot it; local deletion cannot remotely wipe peer copies.
- Losing all enrolled phones and the recovery code makes cloud recovery impossible.
- CSI and `RANK_POLICY_2` are engineering heuristics, not validated battery-failure predictors or emergency dispatch systems.
