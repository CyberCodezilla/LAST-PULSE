"""Render a crisp 2x retina FrostRelay-framed video poster for GitHub README.

Takes the user's source thumbnail (1920x1080) without modifying it, places it
uncropped (exact 16:9) inside a slim anodized hairline frame with subtle cinema
chrome, exact chapter scrubber ticks from the 1.05x under-3-minute demo cut,
and transparent outer corners for GitHub Light and Dark themes.

Usage:
  python scripts/render_readme_demo_frame.py --input "C:/Users/Win10/Downloads/FrostRelay-LASTPULSE.jpg"
  python scripts/render_readme_demo_frame.py --input "..." --qa-dir "C:/path/to/qa"
"""
from __future__ import annotations

import argparse
import base64
import io
import pathlib

from PIL import Image, ImageDraw
from playwright.sync_api import sync_playwright

ROOT = pathlib.Path(__file__).resolve().parents[1]
DEFAULT_OUT = ROOT / "docs" / "media" / "demo-player-frame.webp"
FONT_DIR_BARLOW = ROOT / "web" / "node_modules" / "@fontsource" / "barlow-condensed" / "files"
FONT_DIR_SOURCE = ROOT / "web" / "node_modules" / "@fontsource" / "source-sans-3" / "files"

# Exact chapter cut timestamps (seconds) from the 1.05x under-3-minute master (177.402 s)
DURATION_S = 177.402
CHAPTER_CUTS_S = [13, 32, 44, 54, 67, 81, 92, 106, 124, 138, 152, 165]

# Exact 2x retina dimensions (displayed at width="800" in README.md)
CANVAS_W = 1600
ART_W = 1592
ART_H = 896
PAD_OUTER = 2  # transparent outer gutter so rounded border never clips
BORDER_W = 2   # 1 px visual hairline at width="800"
TOP_BAR_H = 48
BOT_BAR_H = 54
CANVAS_H = PAD_OUTER * 2 + BORDER_W * 2 + TOP_BAR_H + ART_H + BOT_BAR_H  # 1006


def _b64_file(path: pathlib.Path) -> str:
    return base64.b64encode(path.read_bytes()).decode("ascii")


def _b64_resized_art(src: pathlib.Path) -> str:
    with Image.open(src) as im:
        rgb = im.convert("RGB")
        # High-precision Lanczos downscale to exact 16:9 viewport (no crop)
        resized = rgb.resize((ART_W, ART_H), Image.Resampling.LANCZOS)
        buf = io.BytesIO()
        resized.save(buf, format="PNG", compress_level=6)
        return base64.b64encode(buf.getvalue()).decode("ascii")


def _build_html(art_b64: str, play_variant: str = "circle-valley") -> str:
    barlow_800 = _b64_file(FONT_DIR_BARLOW / "barlow-condensed-latin-800-normal.woff2")
    source_400 = _b64_file(FONT_DIR_SOURCE / "source-sans-3-latin-400-normal.woff2")
    source_600 = _b64_file(FONT_DIR_SOURCE / "source-sans-3-latin-600-normal.woff2")
    source_700 = _b64_file(FONT_DIR_SOURCE / "source-sans-3-latin-700-normal.woff2")

    ticks_html = "\n".join(
        f'<span class="tick" style="left:{(t / DURATION_S) * 100:.3f}%;"></span>'
        for t in CHAPTER_CUTS_S
    )

    if play_variant == "circle-valley":
        # Positioned in the open sky/valley corridor between "LAST PULSE" (x~41%)
        # and the hiker's poles (x~55.5%), keeping art, text, hiker & phone clear.
        overlay_html = """
        <div class="play-trigger play-valley" aria-hidden="true">
          <div class="play-halo">
            <div class="play-disc">
              <svg width="42" height="42" viewBox="0 0 24 24" fill="none">
                <path d="M8.5 5.8v12.4a1 1 0 0 0 1.52.85l9.9-6.2a1 1 0 0 0 0-1.7l-9.9-6.2A1 1 0 0 0 8.5 5.8Z" fill="#08121e"/>
              </svg>
            </div>
          </div>
        </div>
        """
    elif play_variant == "pill-valley":
        overlay_html = """
        <div class="play-trigger play-pill-wrap" aria-hidden="true">
          <div class="play-pill">
            <span class="play-pill-dot">
              <svg width="26" height="26" viewBox="0 0 24 24" fill="none">
                <path d="M8.5 5.8v12.4a1 1 0 0 0 1.52.85l9.9-6.2a1 1 0 0 0 0-1.7l-9.9-6.2A1 1 0 0 0 8.5 5.8Z" fill="#08121e"/>
              </svg>
            </span>
            <span class="play-pill-label">Play demo</span>
            <span class="play-pill-time">2:57</span>
          </div>
        </div>
        """
    elif play_variant == "circle-center":
        overlay_html = """
        <div class="play-trigger play-center" aria-hidden="true">
          <div class="play-halo">
            <div class="play-disc">
              <svg width="46" height="46" viewBox="0 0 24 24" fill="none">
                <path d="M8.5 5.8v12.4a1 1 0 0 0 1.52.85l9.9-6.2a1 1 0 0 0 0-1.7l-9.9-6.2A1 1 0 0 0 8.5 5.8Z" fill="#08121e"/>
              </svg>
            </div>
          </div>
        </div>
        """
    else:
        raise ValueError(f"Unknown play_variant: {play_variant}")

    return f"""<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<style>
  @font-face {{
    font-family: 'Barlow Condensed';
    font-weight: 800;
    src: url(data:font/woff2;base64,{barlow_800}) format('woff2');
  }}
  @font-face {{
    font-family: 'Source Sans 3';
    font-weight: 400;
    src: url(data:font/woff2;base64,{source_400}) format('woff2');
  }}
  @font-face {{
    font-family: 'Source Sans 3';
    font-weight: 600;
    src: url(data:font/woff2;base64,{source_600}) format('woff2');
  }}
  @font-face {{
    font-family: 'Source Sans 3';
    font-weight: 700;
    src: url(data:font/woff2;base64,{source_700}) format('woff2');
  }}
  * {{ box-sizing: border-box; margin: 0; padding: 0; }}
  html, body {{
    width: {CANVAS_W}px;
    height: {CANVAS_H}px;
    background: transparent;
    overflow: hidden;
    -webkit-font-smoothing: antialiased;
    font-family: 'Source Sans 3', system-ui, -apple-system, sans-serif;
  }}
  .canvas {{
    width: {CANVAS_W}px;
    height: {CANVAS_H}px;
    padding: {PAD_OUTER}px;
    background: transparent;
  }}
  .frame-outer {{
    width: 100%;
    height: 100%;
    padding: {BORDER_W}px;
    border-radius: 26px;
    background: linear-gradient(
      135deg,
      rgba(125, 211, 252, 0.56) 0%,
      rgba(94, 234, 212, 0.24) 44%,
      rgba(148, 163, 184, 0.20) 68%,
      rgba(255, 118, 46, 0.48) 100%
    );
  }}
  .frame-inner {{
    width: 100%;
    height: 100%;
    border-radius: 24px;
    overflow: hidden;
    background: #08121e;
    display: flex;
    flex-direction: column;
  }}

  /* Slim anodized top cinema header */
  .topbar {{
    height: {TOP_BAR_H}px;
    padding: 0 22px;
    background: linear-gradient(180deg, #0b1827 0%, #08121e 100%);
    border-bottom: 1px solid rgba(125, 211, 252, 0.14);
    display: flex;
    align-items: center;
    justify-content: space-between;
  }}
  .top-left {{
    display: flex;
    align-items: center;
    gap: 11px;
  }}
  .brand-word {{
    font-family: 'Barlow Condensed', sans-serif;
    font-weight: 800;
    font-size: 21px;
    letter-spacing: 0.08em;
    color: #e8f3fd;
    line-height: 1;
    transform: translateY(-0.5px);
  }}
  .brand-by {{
    font-size: 16px;
    font-weight: 600;
    color: #8ba4bc;
    line-height: 1;
  }}
  .v-sep {{
    width: 1px;
    height: 16px;
    background: rgba(125, 211, 252, 0.20);
    margin: 0 3px;
  }}
  .top-title {{
    font-size: 16.5px;
    font-weight: 600;
    color: #cde0f1;
    letter-spacing: 0.01em;
  }}
  .top-right {{
    display: flex;
    align-items: center;
    gap: 14px;
    font-family: 'Cascadia Mono', Consolas, ui-monospace, monospace;
    font-size: 14.5px;
    color: #9cb4c9;
  }}
  .spec-chip {{
    display: inline-flex;
    align-items: center;
    gap: 7px;
    padding: 4px 10px;
    border-radius: 999px;
    background: rgba(16, 32, 51, 0.92);
    border: 1px solid rgba(125, 211, 252, 0.20);
    color: #d6e9f8;
    font-size: 13.5px;
    font-weight: 600;
  }}
  .dot-live {{
    width: 7px;
    height: 7px;
    border-radius: 50%;
    background: #ff762e;
  }}

  /* Full 16:9 artwork viewport — zero cropping */
  .stage {{
    position: relative;
    width: {ART_W}px;
    height: {ART_H}px;
    background: #050c15;
    overflow: hidden;
  }}
  .poster-img {{
    display: block;
    width: {ART_W}px;
    height: {ART_H}px;
  }}
  .edge-scrim {{
    position: absolute;
    inset: 0;
    background:
      linear-gradient(180deg, rgba(5, 12, 21, 0.14) 0%, rgba(5, 12, 21, 0) 9%, rgba(5, 12, 21, 0) 89%, rgba(5, 12, 21, 0.34) 100%);
    pointer-events: none;
  }}

  /* Play trigger variants */
  .play-trigger {{
    position: absolute;
    pointer-events: none;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 10px;
  }}
  .play-valley {{
    left: 48.8%;
    top: 46.2%;
    transform: translate(-50%, -50%);
  }}
  .play-center {{
    left: 50%;
    top: 50%;
    transform: translate(-50%, -50%);
  }}
  .play-halo {{
    width: 108px;
    height: 108px;
    border-radius: 50%;
    background: rgba(8, 18, 30, 0.42);
    border: 1.5px solid rgba(255, 255, 255, 0.34);
    backdrop-filter: blur(10px);
    -webkit-backdrop-filter: blur(10px);
    box-shadow: 0 14px 40px rgba(0, 0, 0, 0.48), inset 0 1px 0 rgba(255, 255, 255, 0.28);
    display: grid;
    place-items: center;
  }}
  .play-disc {{
    width: 80px;
    height: 80px;
    border-radius: 50%;
    background: linear-gradient(145deg, #ff8f4e 0%, #ff762e 65%, #ec621c 100%);
    box-shadow: 0 8px 24px rgba(255, 118, 46, 0.45), inset 0 1.5px 0 rgba(255, 255, 255, 0.42);
    display: grid;
    place-items: center;
    padding-left: 3px;
  }}
  .play-caption {{
    font-family: 'Barlow Condensed', sans-serif;
    font-weight: 800;
    font-size: 15px;
    letter-spacing: 0.22em;
    color: #f0f8ff;
    padding: 3px 11px;
    border-radius: 999px;
    background: rgba(8, 18, 30, 0.62);
    border: 1px solid rgba(125, 211, 252, 0.24);
    backdrop-filter: blur(6px);
  }}

  .play-pill-wrap {{
    left: 48.2%;
    top: 47.0%;
    transform: translate(-50%, -50%);
  }}
  .play-pill {{
    display: inline-flex;
    align-items: center;
    gap: 12px;
    padding: 9px 20px 9px 9px;
    border-radius: 999px;
    background: rgba(8, 18, 30, 0.78);
    border: 1.5px solid rgba(255, 118, 46, 0.72);
    backdrop-filter: blur(12px);
    box-shadow: 0 16px 38px rgba(0, 0, 0, 0.56);
    white-space: nowrap;
  }}
  .play-pill-dot {{
    width: 48px;
    height: 48px;
    border-radius: 50%;
    background: #ff762e;
    display: grid;
    place-items: center;
    padding-left: 2px;
  }}
  .play-pill-label {{
    font-family: 'Source Sans 3', sans-serif;
    font-weight: 700;
    font-size: 20px;
    color: #f0f8ff;
  }}
  .play-pill-time {{
    font-family: 'Cascadia Mono', Consolas, monospace;
    font-size: 16px;
    color: #7dd3fc;
    padding-left: 2px;
  }}

  /* Slim bottom scrubber & player bar */
  .botbar {{
    position: relative;
    height: {BOT_BAR_H}px;
    background: linear-gradient(180deg, #091523 0%, #07101a 100%);
    display: flex;
    flex-direction: column;
    justify-content: space-between;
  }}
  .scrubber {{
    position: relative;
    width: 100%;
    height: 5px;
    background: rgba(148, 163, 184, 0.20);
  }}
  .scrubber-fill {{
    position: absolute;
    left: 0;
    top: 0;
    bottom: 0;
    width: 2.2%;
    background: linear-gradient(90deg, #ff762e, #ff9957);
  }}
  .scrubber-knob {{
    position: absolute;
    left: 2.2%;
    top: 50%;
    width: 11px;
    height: 11px;
    border-radius: 50%;
    background: #ff8c4e;
    border: 2px solid #08121e;
    transform: translate(-50%, -50%);
    box-shadow: 0 0 0 1px rgba(255, 118, 46, 0.65);
  }}
  .tick {{
    position: absolute;
    top: 0;
    bottom: 0;
    width: 2px;
    background: #07101a;
    opacity: 0.92;
  }}
  .controls {{
    flex: 1;
    padding: 0 22px;
    display: flex;
    align-items: center;
    justify-content: space-between;
  }}
  .ctl-left {{
    display: flex;
    align-items: center;
    gap: 13px;
  }}
  .ctl-action {{
    font-size: 17.5px;
    font-weight: 700;
    color: #eaf4fd;
    letter-spacing: 0.01em;
  }}
  .ctl-sub {{
    font-size: 16px;
    font-weight: 400;
    color: #8fa8bf;
  }}
  .ctl-dot {{
    color: rgba(125, 211, 252, 0.45);
    font-size: 16px;
  }}
  .ctl-right {{
    display: flex;
    align-items: center;
    gap: 11px;
    font-family: 'Cascadia Mono', Consolas, ui-monospace, monospace;
    font-size: 14.5px;
    color: #a9c1d6;
  }}
  .mini-badge {{
    padding: 2.5px 8px;
    border-radius: 5px;
    border: 1px solid rgba(125, 211, 252, 0.24);
    background: rgba(16, 32, 51, 0.85);
    color: #cfe4f5;
    font-size: 12.5px;
    font-weight: 700;
    letter-spacing: 0.04em;
    line-height: 1.25;
  }}
</style>
</head>
<body>
  <div class="canvas">
    <div class="frame-outer">
      <div class="frame-inner">
        <header class="topbar">
          <div class="top-left">
            <svg width="26" height="26" viewBox="0 0 48 48" aria-hidden="true">
              <circle cx="24" cy="24" r="21" fill="#0d1c2e" stroke="#ff762e" stroke-width="3.0"/>
              <polyline points="10,29 17,29 21,16 26,33 30,22 34,29 39,29" fill="none" stroke="#7dd3fc" stroke-width="3.5" stroke-linecap="round" stroke-linejoin="round"/>
            </svg>
            <span class="brand-word">LASTPULSE</span>
            <span class="brand-by">By FrostRelay</span>
            <span class="v-sep"></span>
            <span class="top-title">Two-Phone Demo &amp; Live AWS Recovery</span>
          </div>
          <div class="top-right">
            <span class="spec-chip"><span class="dot-live"></span>1080p HD</span>
          </div>
        </header>

        <main class="stage">
          <img class="poster-img" src="data:image/png;base64,{art_b64}" alt="">
          <div class="edge-scrim"></div>
          {overlay_html}
        </main>

        <footer class="botbar">
          <div class="scrubber">
            <div class="scrubber-fill"></div>
            {ticks_html}
            <div class="scrubber-knob"></div>
          </div>
          <div class="controls">
            <div class="ctl-left">
              <svg width="17" height="17" viewBox="0 0 24 24" fill="none" aria-hidden="true">
                <path d="M7.5 4.8v14.4a.8.8 0 0 0 1.22.68l11.5-7.2a.8.8 0 0 0 0-1.36L8.72 4.12A.8.8 0 0 0 7.5 4.8Z" fill="#ff762e"/>
              </svg>
              <span class="ctl-action">Watch on YouTube</span>
              <span class="ctl-dot">·</span>
              <span class="ctl-sub">Offline transfer → Phone A dies → AWS ap-south-1 restore</span>
            </div>
            <div class="ctl-right">
              <span>0:00 / 2:57</span>
              <span class="mini-badge">CC</span>
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="#7dd3fc" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                <path d="M7 17 17 7"/>
                <path d="M8 7h9v9"/>
              </svg>
            </div>
          </div>
        </footer>
      </div>
    </div>
  </div>
</body>
</html>
"""


def _render_variant(browser, art_b64: str, variant: str, out_png: pathlib.Path, out_webp: pathlib.Path | None = None) -> None:
    page = browser.new_page(viewport={"width": CANVAS_W, "height": CANVAS_H}, device_scale_factor=1)
    page.set_content(_build_html(art_b64, play_variant=variant), wait_until="load")
    page.evaluate("() => document.fonts.ready")
    page.screenshot(path=str(out_png), omit_background=True, full_page=False)
    page.close()
    if out_webp is not None:
        with Image.open(out_png) as im:
            rgba = im.convert("RGBA")
            rgba.save(out_webp, format="WEBP", quality=94, method=6, exact=True)


def _save_theme_qa(webp_path: pathlib.Path, out_path: pathlib.Path) -> None:
    """Composite framed poster onto GitHub Dark (#0d1117) and Light (#ffffff) strips."""
    with Image.open(webp_path) as im:
        src = im.convert("RGBA").resize((800, round(800 * im.height / im.width)), Image.Resampling.LANCZOS)
    pad = 28
    w = src.width + pad * 2
    h = src.height * 2 + pad * 3 + 48
    sheet = Image.new("RGB", (w, h), (13, 17, 23))
    draw = ImageDraw.Draw(sheet)

    # Dark section
    draw.rectangle([0, 0, w, src.height + pad * 2 + 24], fill=(13, 17, 23))
    draw.text((pad, 10), "GitHub Dark (#0d1117) — displayed at width=800", fill=(180, 198, 214))
    sheet.paste(src, (pad, 28 + pad // 2), src)

    # Light section
    y_light = src.height + pad * 2 + 24
    draw.rectangle([0, y_light, w, h], fill=(255, 255, 255))
    draw.text((pad, y_light + 10), "GitHub Light (#ffffff) — displayed at width=800", fill=(45, 55, 72))
    sheet.paste(src, (pad, y_light + 28 + pad // 2), src)
    sheet.save(out_path, format="PNG")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", required=True, type=pathlib.Path)
    parser.add_argument("--output", default=DEFAULT_OUT, type=pathlib.Path)
    parser.add_argument("--variant", default="circle-valley", choices=["circle-valley", "pill-valley", "circle-center"])
    parser.add_argument("--qa-dir", type=pathlib.Path, default=None)
    parser.add_argument("--all-candidates", action="store_true")
    args = parser.parse_args()

    art_b64 = _b64_resized_art(args.input)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    qa_dir = args.qa_dir
    if qa_dir is not None:
        qa_dir.mkdir(parents=True, exist_ok=True)

    with sync_playwright() as p:
        browser = p.chromium.launch()
        if args.all_candidates and qa_dir is not None:
            for v in ("circle-valley", "pill-valley", "circle-center"):
                png_p = qa_dir / f"candidate_{v}.png"
                _render_variant(browser, art_b64, v, png_p, out_webp=None)
                print(f"wrote {png_p} ({png_p.stat().st_size} bytes)")
        else:
            tmp_png = (qa_dir or args.output.parent) / "_demo_frame_tmp.png"
            _render_variant(browser, art_b64, args.variant, tmp_png, out_webp=args.output)
            print(f"wrote {args.output} ({args.output.stat().st_size} bytes, {CANVAS_W}x{CANVAS_H})")
            if qa_dir is not None:
                theme_qa = qa_dir / "theme_qa_dark_light.png"
                _save_theme_qa(args.output, theme_qa)
                print(f"wrote {theme_qa}")
            else:
                tmp_png.unlink(missing_ok=True)
        browser.close()


if __name__ == "__main__":
    main()
