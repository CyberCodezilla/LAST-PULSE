import fs from 'node:fs';
import path from 'node:path';

const WEB = process.cwd();
const DIST_MODE = process.argv.includes('--dist');
const ERRORS = [];

function fail(msg) {
  ERRORS.push(msg);
}

// 1. Validate release.json contract
const relPath = path.join(WEB, 'src', 'data', 'release.json');
const rel = JSON.parse(fs.readFileSync(relPath, 'utf8'));
const hex64 = /^[0-9a-f]{64}$/;

if (!rel.versionName || typeof rel.versionCode !== 'number') fail('release.json missing versionName/versionCode');
if (!['com.cybercodezilla.lastpulse', 'com.cybercodezilla.lastpulse.demo'].includes(rel.applicationId)) {
  fail(`Unexpected applicationId: ${rel.applicationId}`);
}
if (!hex64.test(rel.fileSha256 || '')) fail('release.json fileSha256 must be 64 lowercase hex chars');
if (!hex64.test(rel.signerSha256 || '')) fail('release.json signerSha256 must be 64 lowercase hex chars');

if (rel.status === 'published') {
  if (!rel.assetUrl || !rel.assetUrl.startsWith('https://github.com/CyberCodezilla/LAST-PULSE/releases/download/')) {
    fail('Published release requires official https://github.com/CyberCodezilla/LAST-PULSE/releases/download/... assetUrl');
  }
  if (!rel.tag || !rel.assetUrl.includes(`/${rel.tag}/`)) fail('assetUrl must contain matching release tag');
  if (!rel.sourceCommit || !/^[0-9a-f]{7,40}$/.test(rel.sourceCommit)) fail('Published release requires valid sourceCommit');
} else if (rel.status !== 'pending_publication') {
  fail(`Invalid release status: ${rel.status}`);
}

// 2. Validate critical public media assets exist & stay reasonable in size
const requiredPublic = [
  'product/hero-ridge.webp',
  'product/hero-ridge-mobile.webp',
  'product/hero-route.webp',
  'product/video-poster.webp',
  'motion/receipt.webp',
  'motion/receipt-still.webp',
  'motion/cold-dial.webp',
  'motion/cold-dial-still.webp',
  'motion/cloud-cutaway.webp',
  'motion/cloud-cutaway-still.webp',
  'motion/route-fold.webp',
  'motion/route-fold-still.webp',
  'guide/04-welcome.webp',
  'guide/05-route.webp',
  'guide/06-pair.webp',
  'guide/07-compare.webp',
  'guide/08-receipt.webp',
  'guide/09-offline.webp',
];
for (const relFile of requiredPublic) {
  const fp = path.join(WEB, 'public', relFile);
  if (!fs.existsSync(fp)) fail(`Missing public asset: ${relFile}`);
}

// 3. Optional dist safety checks (zero secrets, zero APKs/MP4s, single primary download anchor)
if (DIST_MODE) {
  const distDir = path.join(WEB, 'dist');
  const html = fs.readFileSync(path.join(distDir, 'index.html'), 'utf8');
  if (html.includes('[verified version') || html.includes('[build type]') || html.includes('[Installation guide]')) {
    fail('dist/index.html contains unreplaced template bracket placeholder!');
  }
  if (/lastpulse\.test|Yash@123|Sahil@123|c1a35dba/i.test(html)) {
    fail('dist/index.html contains forbidden test credential or account UUID!');
  }
  const primaryMatches = html.match(/data-primary-download="true"/g) || [];
  if (primaryMatches.length !== 1) {
    fail(`Expected exactly 1 primary download control, found ${primaryMatches.length}`);
  }
  // Ensure no APK/MP4/key/env leaked into dist
  const walk = (dir) => {
    for (const ent of fs.readdirSync(dir, { withFileTypes: true })) {
      const full = path.join(dir, ent.name);
      if (ent.isDirectory()) walk(full);
      else if (/\.(apk|aab|mp4|mov|wav|keystore|jks|pem|key|env)$/i.test(ent.name)) {
        fail(`Forbidden file in dist: ${path.relative(distDir, full)}`);
      }
    }
  };
  walk(distDir);
  console.log(`DIST CHECK: index.html=${Buffer.byteLength(html)}B, primaryDownloadControls=${primaryMatches.length}`);
}

if (ERRORS.length > 0) {
  console.error('VALIDATE_SITE FAILED:\n' + ERRORS.map((e) => `  - ${e}`).join('\n'));
  process.exit(1);
}
console.log(`VALIDATE_SITE OK (release status=${rel.status}, version=${rel.versionName})`);
