"""End-to-end Playwright QA + responsive matrix + 4 README site screenshot captures for LASTPULSE by FrostRelay."""
import pathlib
import subprocess
import sys
import time
from PIL import Image
from playwright.sync_api import sync_playwright

ROOT = pathlib.Path(r"C:\Users\Win10\Desktop\Last-Pulse-launch")
WEB = ROOT / "web"
SITE_MEDIA = ROOT / "docs" / "media" / "site"
QA_OUT = pathlib.Path(r"C:\Users\Win10\Desktop\lastpulse-launch-state\site_qa")
SITE_MEDIA.mkdir(parents=True, exist_ok=True)
QA_OUT.mkdir(parents=True, exist_ok=True)

PORT = 4321
BASE_URL = f"http://127.0.0.1:{PORT}/"

def wait_for_server(url: str, timeout: float = 15.0):
    import urllib.request
    t0 = time.time()
    while time.time() - t0 < timeout:
        try:
            with urllib.request.urlopen(url, timeout=2) as r:
                if r.status == 200:
                    return
        except Exception:
            time.sleep(0.25)
    raise RuntimeError(f"Preview server did not respond at {url}")

def save_webp(src_png: pathlib.Path, dst_webp: pathlib.Path, max_w: int = 1280, quality: int = 86):
    im = Image.open(src_png).convert("RGB")
    if im.width > max_w:
        nh = int(round(im.height * (max_w / im.width)))
        im = im.resize((max_w, nh), Image.Resampling.LANCZOS)
    im.save(dst_webp, "WEBP", quality=quality, method=6)
    print(f"CAP {dst_webp.relative_to(ROOT)} ({im.width}x{im.height}, {dst_webp.stat().st_size:,} B)")

def main():
    srv = subprocess.Popen(
        ["python", "-m", "http.server", str(PORT), "--bind", "127.0.0.1", "--directory", str(WEB / "dist")],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    errors = []
    console_errs = []
    try:
        wait_for_server(BASE_URL)
        with sync_playwright() as p:
            browser = p.chromium.launch(headless=True)

            # 1. Responsive matrix (no horizontal overflow!)
            widths = [320, 360, 390, 412, 768, 1024, 1440]
            for w in widths:
                h = 800 if w <= 412 else 900
                ctx = browser.new_context(viewport={"width": w, "height": h})
                pg = ctx.new_page()
                pg.on("console", lambda m: console_errs.append(m.text) if m.type == "error" else None)
                pg.goto(BASE_URL, wait_until="networkidle")
                pg.evaluate("document.fonts.ready")
                scroll_w = pg.evaluate("document.documentElement.scrollWidth")
                inner_w = pg.evaluate("window.innerWidth")
                if scroll_w > inner_w + 1:
                    errors.append(f"Horizontal overflow at {w}px: scrollWidth={scroll_w} > innerWidth={inner_w}")
                if w == 360:
                    dl_box = pg.locator("#primary-download").bounding_box()
                    if not dl_box or dl_box["y"] + dl_box["height"] > 800:
                        errors.append(f"Primary download button below fold at 360x800: {dl_box}")
                    pg.screenshot(path=str(QA_OUT / "mobile_360_hero.png"))
                ctx.close()
            print(f"RESPONSIVE_MATRIX checked {len(widths)} widths (overflow_errors={len(errors)})")

            # 2. Interactive North Gate handoff flow + keyboard focus check
            ctx = browser.new_context(viewport={"width": 1280, "height": 900})
            pg = ctx.new_page()
            pg.goto(BASE_URL, wait_until="networkidle")
            pg.evaluate("document.fonts.ready")

            # Confirm single primary download link
            pcount = pg.locator('[data-primary-download="true"]').count()
            if pcount != 1:
                errors.append(f"Expected 1 primary download control, got {pcount}")

            # Walk the North Gate story: Share -> Edit -> Off -> Inspect -> Replay
            pg.locator("#btn-share").click()
            pg.wait_for_timeout(1600)
            st = pg.locator("#receipt-demo").get_attribute("data-state")
            if st != "saved":
                errors.append(f"Expected state=saved after share, got {st}")
            # Verify hidden buttons are truly invisible (catches CSS display overriding [hidden]!)
            if pg.locator("#btn-share").is_visible():
                errors.append("#btn-share remained visible after state=saved!")
            pg.locator("#btn-edit").click()
            pg.wait_for_timeout(150)
            if pg.locator("#receipt-demo").get_attribute("data-state") != "edited":
                errors.append("Expected state=edited after add checkpoint")
            pg.locator("#btn-poweroff").click()
            pg.wait_for_timeout(350)
            pg.locator("#btn-inspect").click()
            pg.wait_for_timeout(200)
            if not pg.locator("#saved-drawer").is_visible():
                errors.append("Saved drawer not visible after inspect")
            pg.screenshot(path=str(QA_OUT / "desktop_handoff_inspected.png"))
            pg.locator("#btn-replay").click()
            pg.wait_for_timeout(150)
            if pg.locator("#receipt-demo").get_attribute("data-state") != "start":
                errors.append("Replay did not reset state to start")
            if pg.locator("#saved-drawer").is_visible():
                errors.append("Saved drawer stayed visible after replay!")

            # 3. Role switcher in MissionGuide
            pg.locator('.role-btn[data-role="creator"]').click()
            if pg.locator("#guide-list").get_attribute("data-active-role") != "creator":
                errors.append("Role switcher failed for creator")
            pg.locator('.role-btn[data-role="both"]').click()

            # 4. Verify copy checksum button exists & release details visible in HTML
            pg.locator("#verify-download summary").click()
            sha = pg.locator("#apk-sha256").inner_text().strip()
            if len(sha) != 64:
                errors.append(f"Invalid SHA-256 length in DOM: {sha}")

            # 4b. Verify click-to-load YouTube iframe fills #film-box cleanly (catches scoped-CSS clipping!)
            pg.locator("#film-play").scroll_into_view_if_needed()
            pg.locator("#film-play").click()
            pg.wait_for_timeout(400)
            yt_check = pg.evaluate("""() => {
              const box = document.querySelector('#film-box').getBoundingClientRect();
              const f = document.querySelector('#film-box iframe');
              if (!f) return { ok: false, reason: 'no iframe' };
              const fr = f.getBoundingClientRect();
              return {
                ok: f.src.includes('OK9AzPCjnZY') && Math.abs(fr.y - box.y) < 3 && Math.abs(fr.width - box.width) < 3 && Math.abs(fr.height - box.height) < 3,
                src: f.src, topDelta: fr.y - box.y, dw: fr.width - box.width, dh: fr.height - box.height
              };
            }""")
            if not yt_check["ok"]:
                errors.append(f"YouTube iframe geometry failed: {yt_check}")
            pg.locator("#film-close").click()
            if pg.locator("#film-box iframe").count() != 0:
                errors.append("Close player did not remove iframe")
            ctx.close()

            # 5. Reduced motion check (ensures inline SVG instruments immediately settle without JS transitions!)
            ctx_rm = browser.new_context(viewport={"width": 1280, "height": 900}, reduced_motion="reduce")
            pg_rm = ctx_rm.new_page()
            pg_rm.goto(BASE_URL, wait_until="networkidle")
            pg_rm.locator("#technology").scroll_into_view_if_needed()
            pg_rm.wait_for_timeout(300)
            active_cnt = pg_rm.locator("[data-instrument].is-active").count()
            if active_cnt != 3:
                errors.append(f"Expected 3 active SVG instruments under reduced-motion, got {active_cnt}")
            ctx_rm.close()

            # 5b. Visual inspection screenshots of the redesigned interactive board, receipt slip & 3 SVG instruments!
            ctx_vis = browser.new_context(viewport={"width": 1280, "height": 900})
            pv = ctx_vis.new_page()
            pv.goto(BASE_URL, wait_until="networkidle")
            pv.evaluate("document.fonts.ready")
            pv.evaluate("document.querySelector('.site-header').style.position='static'")
            pv.locator("#how-it-works .field-mat").scroll_into_view_if_needed()
            pv.wait_for_timeout(350)
            pv.locator("#how-it-works .field-mat").screenshot(path=str(QA_OUT / "new_handoff_start.png"))
            pv.locator("#btn-share").click()
            pv.wait_for_timeout(1600)
            pv.locator("#btn-edit").click()
            pv.wait_for_timeout(350)
            pv.locator("#how-it-works .field-mat").screenshot(path=str(QA_OUT / "new_handoff_edited.png"))
            pv.locator(".receipt-strip").scroll_into_view_if_needed()
            pv.wait_for_timeout(250)
            pv.locator(".receipt-strip").screenshot(path=str(QA_OUT / "new_receipt_strip.png"))
            pv.locator('[data-instrument="dial"]').scroll_into_view_if_needed()
            pv.wait_for_timeout(1200)
            pv.locator('[data-instrument="dial"]').screenshot(path=str(QA_OUT / "new_dial.png"))
            pv.locator('[data-instrument="map"]').scroll_into_view_if_needed()
            pv.wait_for_timeout(1400)
            pv.locator('[data-instrument="map"]').screenshot(path=str(QA_OUT / "new_map.png"))
            ctx_vis.close()

            # 6. Capture the 4 curated README site screenshots into docs/media/site/
            # (a) landing-desktop.webp (1440x900 hero)
            c1 = browser.new_context(viewport={"width": 1440, "height": 900}, device_scale_factor=1)
            p1 = c1.new_page()
            p1.goto(BASE_URL, wait_until="networkidle")
            p1.evaluate("document.fonts.ready")
            p1.wait_for_timeout(850)  # let 700ms phone settle finish!
            tmp = QA_OUT / "_tmp_desktop.png"
            p1.screenshot(path=str(tmp))
            save_webp(tmp, SITE_MEDIA / "landing-desktop.webp", 1280, 86)

            # (c) first-mission.webp (1280 wide guide showing creator & companion — hide sticky header during element crop)
            p1.set_viewport_size({"width": 1280, "height": 900})
            p1.evaluate("document.querySelector('.site-header').style.position='static'")
            p1.locator("#guide").scroll_into_view_if_needed()
            p1.wait_for_timeout(450)
            tmp_g = QA_OUT / "_tmp_guide.png"
            p1.locator("#guide").screenshot(path=str(tmp_g))
            p1.evaluate("document.querySelector('.site-header').style.position=''")
            # Crop top ~640px cleanly (header + Step 1 + Step 2) so it stays crisp in README
            gim = Image.open(tmp_g).convert("RGB")
            gim = gim.crop((0, 0, gim.width, min(gim.height, 740)))
            gim.save(tmp_g)
            save_webp(tmp_g, SITE_MEDIA / "first-mission.webp", 1200, 86)
            c1.close()

            # (b) install-android.webp & (d) verified-copy.webp (390x844 CSS @ 2x)
            c2 = browser.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2)
            p2 = c2.new_page()
            p2.goto(BASE_URL, wait_until="networkidle")
            p2.evaluate("document.fonts.ready")
            p2.locator("#install").scroll_into_view_if_needed()
            p2.wait_for_timeout(350)
            tmp_i = QA_OUT / "_tmp_install.png"
            p2.screenshot(path=str(tmp_i))
            save_webp(tmp_i, SITE_MEDIA / "install-android.webp", 780, 86)

            p2.locator("#how-it-works").scroll_into_view_if_needed()
            p2.locator("#btn-share").click()
            p2.wait_for_timeout(1600)
            tmp_v = QA_OUT / "_tmp_verified.png"
            p2.screenshot(path=str(tmp_v))
            save_webp(tmp_v, SITE_MEDIA / "verified-copy.webp", 780, 86)
            c2.close()

            browser.close()
    finally:
        srv.terminate()
        srv.wait(timeout=5)

    if console_errs:
        errors.append(f"Console errors: {console_errs}")
    if errors:
        print("QA FAILED:\n" + "\n".join(f"  - {e}" for e in errors))
        sys.exit(1)
    print("ALL_PLAYWRIGHT_QA_PASSED (0 console errors, 0 overflow, all interactions & reduced-motion verified)")

if __name__ == "__main__":
    main()
