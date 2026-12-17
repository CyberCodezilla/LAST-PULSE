# Operational & Incident Runbook (`docs/incident-runbook.md`)

## Triage Classification

- **S0**: Suspected privacy leak, key/token exposure, tampered-data acceptance, or misleading safety/SOS claim.
- **S1**: Offline route read, peer replication, or cloud recovery broken.
- **S2**: Degraded UX, link flap, or permission friction.

## First-Line User Guidance

- **Cannot find peer**: Verify Bluetooth/Wi-Fi are enabled, Nearby permissions granted, and phones are within close proximity; fall back to local route card if needed.
- **Verified copy count zero**: Check current revision number, tap **Verify copy** -> **Reconcile & Flush**, and keep an independent route backup before departing.
- **Clock moved backward**: App enters uncertain-expiry mode and halts transfers; correct system clock or connect for server time.
- **Lost signing key with active cloud backup**: Use **Request Verified Erasure Review** (`POST /v1/missions/{id}/erasure-requests`); no destructive action happens automatically without operator verification.
