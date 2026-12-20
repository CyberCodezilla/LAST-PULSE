export const SITE = {
  appName: 'LASTPULSE',
  teamCredit: 'By FrostRelay',
  canonicalUrl: 'https://lastpulse-frostrelay.vercel.app',
  repoUrl: 'https://github.com/CyberCodezilla/LAST-PULSE',
  releasesUrl: 'https://github.com/CyberCodezilla/LAST-PULSE/releases',
  privacyUrl: 'https://github.com/CyberCodezilla/LAST-PULSE/blob/main/PRIVACY.md',
  securityUrl: 'https://github.com/CyberCodezilla/LAST-PULSE/blob/main/SECURITY.md',
  devicesUrl: 'https://github.com/CyberCodezilla/LAST-PULSE/blob/main/docs/supported-devices.md',
  twoPhoneGuideUrl: 'https://github.com/CyberCodezilla/LAST-PULSE/blob/main/docs/testing/PHYSICAL_TWO_PHONE_TEST.md',
  licenseUrl: 'https://github.com/CyberCodezilla/LAST-PULSE/blob/main/LICENSE',
  // Set once Sahil shares the uploaded YouTube video URL (never guess or fabricate a video ID!)
  film: {
    durationLabel: '2:57',
    title: 'LASTPULSE v1.2 — Offline Two-Phone Transfer & Live AWS Recovery',
    youtubeId: 'OK9AzPCjnZY' as string,
    watchUrl: 'https://youtu.be/OK9AzPCjnZY' as string,
    posterSrc: '/product/video-poster.webp',
    transcriptSummary:
      '0:00 Cold-trail problem · 0:13 Plain Bluetooth vs LASTPULSE · 0:32 Airplane Mode air-gapped setup · 0:54 Nearby pairing & 4-digit SAS · 1:07 SQLite commit + signed ECDSA receipt · 1:21 Live Cold-Stress Index · 1:32 Phone A shutdown survival · 1:46 Zero-knowledge AWS architecture · 2:04 Live upload (ap-south-1) · 2:18 Clean-device READ ONLY restore · 2:32 Signed deletion (DELETING · Gen 2).',
  },
} as const;

export const INSTALL_STEPS = [
  {
    num: '01',
    title: 'Get the Android file',
    body: 'Use Android 10 or newer. Tap the download button once in Chrome or your regular browser. If you opened this page inside a messaging app and the download stalls, open the link in your main browser.',
    callout: 'Check Android 10+ and free space before downloading.',
  },
  {
    num: '02',
    title: 'Open the APK',
    body: 'Tap the download notification, or open Files → Downloads. Confirm the filename matches the official GitHub Release before starting. If the transfer was interrupted, download a fresh copy.',
    callout: 'Compare the SHA-256 digest below if you want extra verification.',
  },
  {
    num: '03',
    title: 'Review Android’s prompt',
    body: 'Android may ask to allow installing from your browser or file manager. Review the prompt carefully — on Pixel phones it opens Settings → Allow from this source. Labels vary by OEM. Leave Play Protect enabled.',
    callout: 'Only grant the source permission for the verified LASTPULSE release.',
  },
  {
    num: '04',
    title: 'Confirm and open',
    body: 'Tap Install, then Open. Afterward you can turn the source permission back off under Settings → Apps → Special app access → Install unknown apps.',
    callout: 'Install the same edition on both phones before pairing.',
  },
  {
    num: '05',
    title: 'Prepare the second phone',
    body: 'Turn on Bluetooth and Wi-Fi on both phones and verify Google Play services is installed. To test offline sharing, turn Airplane Mode on and leave Wi-Fi and Bluetooth enabled with no connected router.',
    callout: 'Zero cellular signal or account is needed for offline route sync.',
  },
] as const;

export const MISSION_STEPS = [
  {
    step: '1',
    moment: 'Create',
    screen: '/guide/04-welcome.webp',
    alt: 'LASTPULSE Welcome screen showing Create Mission (Offline), Join Nearby Mission, and Restore from Cloud buttons.',
    creator: 'Tap Create Mission (Offline). Load Sample 1 or enter Winter Ridge, Pine Fork, a future return time, a fictional checkpoint, and a 1-day window. Leave cloud consent off.',
    companion: 'Tap Join Nearby Mission. Keep both phones unlocked and within arm’s reach.',
  },
  {
    step: '2',
    moment: 'Route',
    screen: '/guide/05-route.webp',
    alt: 'Create Offline Mission screen showing Sample 1, Kufri Ridge Day Loop, meeting point, and checkpoints.',
    creator: 'Check the meeting point and checkpoints. Tap Save & Pair Nearby Peer, grant Nearby permissions if prompted, then tap Start Hosting Nearby (P2P_POINT_TO_POINT).',
    companion: 'Grant the requested Bluetooth / Nearby Wi-Fi permissions and tap Search for Nearby Host.',
  },
  {
    step: '3',
    moment: 'Pair',
    screen: '/guide/06-pair.webp',
    alt: 'Verify Nearby Member hosting screen with live sonar rings, BT ON, Wi-Fi ON, GPS ON chips, and default-off history switch.',
    creator: 'Confirm BT ON and Wi-Fi ON chips light up and the sonar ring is broadcasting. Leave prior mission history off unless intentionally sharing earlier revisions.',
    companion: 'Wait a few seconds while Nearby discovers the host over Bluetooth and Wi-Fi Direct.',
  },
  {
    step: '4',
    moment: 'Compare',
    screen: '/guide/07-compare.webp',
    alt: 'In-person verification screen with the live pairing code masked for privacy.',
    creator: 'Read the full 4-digit pairing code aloud. Only if both phones show the exact same digits, tap Codes Match, check the expected alias and key prefix, then tap Enroll & Send Route.',
    companion: 'Compare in person and tap Codes Match. If the digits differ, tap Decline and start a fresh pairing.',
  },
  {
    step: '5',
    moment: 'Verify',
    screen: '/guide/08-receipt.webp',
    alt: 'Mission Home on Phone A displaying the green verified badge: 1 verified peer copy (rev 1) · VERIFIED.',
    creator: 'Tap Go to Mission Home. Confirm the green card reads 1 verified peer copy (rev 1) · VERIFIED. Tap Verify copy to inspect the signed receipt.',
    companion: 'Tap Open route to confirm the saved meeting point and matching revision number.',
  },
  {
    step: '6',
    moment: 'Survive',
    screen: '/guide/09-offline.webp',
    alt: 'Route Card on Phone B opened offline showing meeting point Forest Gate Trailhead Shelter and three checkpoints.',
    creator: 'In a controlled test, power Phone A off completely after the receipt turns green.',
    companion: 'Force-stop and reopen LASTPULSE offline. Every checkpoint and the meeting point stay readable from SQLite.',
  },
] as const;

export const FAQS = [
  {
    q: 'Does it work on iPhone or in a laptop browser?',
    a: 'The offline Nearby app is Android 10+ only because it uses Google Play services Nearby Connections. On iPhone or desktop, you can still explore the interactive handoff above, watch the demo film, or scan the QR code from an Android phone.',
  },
  {
    q: 'Android blocked the install or says “App not installed”. What should I do?',
    a: 'Verify you downloaded the file from the official CyberCodezilla/LAST-PULSE GitHub Release and compare its SHA-256 checksum. Respect work/school device policies and Play Protect warnings. Do not uninstall an existing app copy with saved routes you still need.',
  },
  {
    q: 'Why can’t the two phones find each other?',
    a: 'Confirm both phones run the same edition (production or demo), Bluetooth and Wi-Fi are turned on, Nearby permissions were granted, and one phone tapped Start Hosting Nearby while the other tapped Search for Nearby Host within ~30 cm.',
  },
  {
    q: 'What if the 4-digit pairing codes don’t match?',
    a: 'Tap Decline immediately on both phones, confirm you are pairing with the intended companion, and restart discovery. No route data leaves Phone A until both people approve the match.',
  },
  {
    q: 'Phone A doesn’t show a verified receipt. Is the copy safe?',
    a: 'No — treat the latest revision as local-only until Phone A verifies a signed receipt matching that exact revision number. Never assume a newer edit replicated without checking both devices.',
  },
  {
    q: 'Does the app secretly track location or upload my contacts?',
    a: 'No. Offline route sharing needs zero account or server. Emergency contacts, private notes, and manual check-ins stay strictly local on paired phones and are excluded from the optional CloudRouteV1 backup payload.',
  },
  {
    q: 'What happens if both phones and the recovery code are lost?',
    a: 'Because cloud backups are client-encrypted under a user-held recovery code, AWS never possesses the decryption key. Losing every enrolled phone and the recovery code makes recovery impossible — never post your recovery code in an issue or email.',
  },
  {
    q: 'Is LASTPULSE a certified SOS or rescue beacon?',
    a: 'No. LASTPULSE is an engineering continuity aid for cold-stressed Android phones. It cannot summon rescue, broadcast live GPS tracks, or predict exact battery shutoff time. Always carry independent maps and safety gear.',
  },
] as const;
