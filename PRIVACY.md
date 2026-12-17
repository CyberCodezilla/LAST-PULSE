# Privacy & Data Handling Notice (`PRIVACY.md`)

## Core Commitments

1. **Offline before cloud**: Mission creation, local route viewing, peer pairing, and peer replication work with no account, DNS, or AWS connectivity.
2. **Least data**: Only information explicitly typed into LASTPULSE and approved for the active mission is stored or shared. No contact-book scraping, gallery access, clipboard capture, or background location tracking.
3. **Two independent keys**: Peer replication uses a per-mission Tink AEAD key; optional creator cloud backup uses a separate 256-bit backup key wrapped with the creator's recovery code.
4. **No false claims**:
   - Nearby Connections SDK may collect vendor usage/diagnostics metadata per Google's SDK documentation.
   - Optional AWS cloud sync exposes operational metadata (Cognito subject ID, opaque mission UUIDs, timestamps, byte counts, and ciphertext hashes) to the backend; plaintext route content stays encrypted client-side.
   - Deleting a local mission stops future sharing and removes local wrapped keys and encrypted Room records, but cannot remotely erase copies already received by trusted peers.
   - Cloud deletion immediately blocks reads and writes and schedules verified cleanup of ciphertext and recovery blobs; an opaque tombstone is retained for 30 days.
   - Missions expire after 1–7 days (user-selected, default 1 day) and cannot be extended indefinitely.
