# Accessibility & Usability Walkthrough (`docs/evidence/usability-and-a11y.md`)

## Implemented Accessibility Controls (Code-Verified)

- **Touch Targets**: All primary & secondary buttons use `Modifier.defaultMinSize(minHeight = 48.dp)` (52–56 dp on primary home/create/pair actions).
- **Color Independence**: Status cards distinguish copy protection in explicit words (`Local only — no verified peer copy` vs `1 verified peer copy (rev N)`) alongside amber/green color coding; `High-contrast winter color mode` toggle available in Local Settings.
- **Reduced Motion**: `Static fallback (reduce motion animations)` toggle replaces animated pending progress indicators with static text.
- **Glove-Friendly Route Reading**: `MissionHomeScreen` answers the three cold-morning questions without scrolling; **Open route** opens `RouteDetailScreen` in 1 tap with zero gestures or keyboard required.
- **Screen-Reader Semantics**: Headings marked with `Modifier.semantics { heading() }`; lock-screen foreground notification text redacts route and location details (`"Mission needs attention"`).

## Queued Physical Hardware Walkthrough (T26 / S5)

- **TalkBack Core Flow**: Pending physical Android device attachment.
- **Large Font Scale (1.3x–2.0x)**: Pending physical device verification.
- **2–3 Non-Builder Novice Pair Timed Study**: Pending physical two-phone session.
