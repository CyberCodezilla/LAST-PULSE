# Security Policy

## Scope & Honest Boundaries

LASTPULSE is a cold-aware cooperative route-card continuity tool for small, trusted Android groups. It is **not** certified emergency equipment, an SOS transmitter, or a battery-life predictor.

- **Local plane**: Peer discovery and replication use Google Play services Nearby Connections (`P2P_POINT_TO_POINT`), human code comparison, pinned ECDSA P-256 device keys, and Google Tink AEAD / AES-256-GCM.
- **Optional cloud plane**: Creator-only encrypted route snapshots protected by a separate 256-bit backup key wrapped under a user-held recovery code (HKDF-SHA256 + AES-256-GCM). AWS never receives the peer mission key, device signing private keys, or plaintext route content.
- **Known residual risks**: An enrolled peer who receives approved mission content can copy or screenshot it; removing a member requires closing the mission and creating a new one with fresh keys; losing all enrolled phones and the recovery code makes cloud recovery impossible.

## Reporting a Vulnerability

Please do not open a public issue with unredacted keys, tokens, or personal route data. Report security concerns privately to the repository maintainers (`CyberCodezilla` / project security contact published on release) with redacted logs and reproduction steps.

## Prohibited Repository Content

Never commit keystores, signing keys, Cognito/API credentials, `local.properties`, raw device serials, or unredacted mission/recording files.
