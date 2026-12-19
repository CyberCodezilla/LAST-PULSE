"""Deterministic bespoke visual renderers for LASTPULSE README Chapters 1–3.

Each chapter uses a completely distinct physical object, material palette,
camera viewpoint, aspect ratio, and animation language:
  1. instrument  (800x360) — Brushed anodized-titanium weather gauge console
  2. blueprint   (800x480) — Pale-blue architectural drafting cutaway sheet
  3. fieldnote   (800x440) — Overhead cream topographic cotton-paper field note

Run:
  python scripts/render_chapter_redesign.py --keyframes
    -> writes design-review keyframes, 4-scene contact sheet (with blind thumbnail
       strip), and 375px mobile preview into ../lastpulse-visual-review
  python scripts/render_chapter_redesign.py --animate
    -> exports optimized GIFs + WebP posters sequentially to docs/media/:
       cold-phones.{gif,-still.webp}, backup-scope.{gif,-still.webp},
       read-only-restore.{gif,-still.webp}
"""
from __future__ import annotations

import argparse
import io
import math
import pathlib

from PIL import Image, ImageDraw, ImageFont
from playwright.sync_api import sync_playwright

ROOT = pathlib.Path(__file__).resolve().parents[1]
MEDIA_DIR = ROOT / "docs" / "media"
DEFAULT_REVIEW_DIR = ROOT.parent / "lastpulse-visual-review"


def ease_spring(x: float) -> float:
    """Gentle physical needle/stamp settle without cartoonish overshoot."""
    x = max(0.0, min(1.0, x))
    return 1.0 - math.exp(-6.2 * x) * math.cos(3.2 * x) * (1.0 - x * 0.4)


def ease_smooth(x: float) -> float:
    x = max(0.0, min(1.0, x))
    return x * x * (3.0 - 2.0 * x)


def cubic_bezier(p0, p1, p2, p3, u: float) -> tuple[float, float]:
    """Evaluate a 2D cubic Bezier curve at parameter u in [0, 1]."""
    mu = 1.0 - u
    x = (
        mu**3 * p0[0]
        + 3 * mu**2 * u * p1[0]
        + 3 * mu * u**2 * p2[0]
        + u**3 * p3[0]
    )
    y = (
        mu**3 * p0[1]
        + 3 * mu**2 * u * p1[1]
        + 3 * mu * u**2 * p2[1]
        + u**3 * p3[1]
    )
    return x, y


# ---------------------------------------------------------------------------
# SCENE 1: WINTER INSTRUMENT DISPLAY (800 x 360)
# ---------------------------------------------------------------------------
def instrument_html(t: float) -> str:
    """t in [0, 8.6] seconds.
    0.0–2.7s: Scale & true readings (A 3.0°C, C 8.0°C, B 18.0°C) with gentle damped needle settle + hold
    2.7–5.0s: Recorded CSI scores & OLED readouts reveal (A 60/100, C 15/100, B 0/100) + calm hold
    5.0–8.6s: Advisory lamp 'Suggested coordinator: Phone B · Group decides' illuminates + 3.0s hold
    """
    # Honest damped mechanical needle settle directly around the real readings (zero fake temps at t=0!)
    damp = math.exp(-5.0 * max(0.0, t)) * math.sin(10.5 * max(0.0, t)) if t < 0.95 else 0.0
    score_p = ease_smooth((t - 2.7) / 0.72)
    rec_p = ease_smooth((t - 5.05) / 0.58)
    frost_glow = 0.24 + 0.08 * math.sin(max(0.0, t) * 1.4)

    def temp_to_x(temp_c: float) -> float:
        # Scale spans -5°C (x=54) to +25°C (x=746) -> 692px for 30°C (23.067 px/°C)
        return 54.0 + ((temp_c + 5.0) / 30.0) * 692.0

    # Small ±0.55°C needle quiver settles to exact source-backed values by t=0.95s
    temp_a = 3.0 - 0.55 * damp
    temp_c = 8.0 + 0.35 * damp
    temp_b = 18.0 + 0.50 * damp
    xa, xc, xb = temp_to_x(temp_a), temp_to_x(temp_c), temp_to_x(temp_b)

    # C callout sits centered in the open bay between A (3°C) and B (18°C) with zero overlap
    c_card_cx = 415.0

    ticks_svg = []
    for deg in range(-5, 26):
        tx = temp_to_x(deg)
        is_major = deg % 5 == 0
        h_len = 22 if is_major else (13 if deg % 2 == 0 else 8)
        sw = 1.6 if is_major else 0.9
        col = "#93D5EE" if deg <= 5 else ("#DCE7F0" if deg < 15 else "#7EEFD0")
        op = "0.95" if is_major else "0.48"
        ticks_svg.append(
            f'<line x1="{tx:.1f}" y1="114" x2="{tx:.1f}" y2="{114 + h_len}" '
            f'stroke="{col}" stroke-width="{sw}" opacity="{op}"/>'
        )
        if is_major:
            lbl = f"{deg}°"
            ticks_svg.append(
                f'<text x="{tx:.1f}" y="152" text-anchor="middle" fill="#B9CAD8" '
                f'font-size="11" font-family="ui-monospace,Consolas,monospace" font-weight="600">{lbl}</text>'
            )

    bar_a = 60.0 * score_p
    bar_c = 15.0 * score_p
    bar_b = 0.0 * score_p

    # Fine Phillips-head machined screw SVG (reused at 4 corners)
    screw_svg = (
        '<svg viewBox="0 0 14 14" width="14" height="14">'
        '<defs><radialGradient id="sg" cx="35%" cy="30%" r="70%">'
        '<stop offset="0%" stop-color="#96A8B8"/>'
        '<stop offset="55%" stop-color="#3F4F5E"/>'
        '<stop offset="100%" stop-color="#141C24"/></radialGradient></defs>'
        '<circle cx="7" cy="7" r="6" fill="url(#sg)" stroke="#0B1117" stroke-width="0.9"/>'
        '<circle cx="7" cy="7" r="4.6" fill="none" stroke="rgba(255,255,255,0.16)" stroke-width="0.5"/>'
        '<g transform="rotate(28 7 7)" stroke="#0A0F14" stroke-width="1.6" stroke-linecap="round">'
        '<line x1="3.6" y1="7" x2="10.4" y2="7"/><line x1="7" y1="3.6" x2="7" y2="10.4"/>'
        '</g></svg>'
    )

    return f"""<!doctype html><html><head><meta charset="utf-8"><style>
*{{box-sizing:border-box;margin:0;padding:0;}}
html,body{{width:800px;height:360px;overflow:hidden;background:#0A1118;
  font-family:'Segoe UI',system-ui,-apple-system,sans-serif;}}
.chassis{{
  position:relative;width:800px;height:360px;
  background:
    repeating-linear-gradient(90deg, rgba(255,255,255,0.015) 0px, rgba(255,255,255,0.015) 1px, transparent 1px, transparent 2px),
    repeating-linear-gradient(0deg, rgba(0,0,0,0.05) 0px, rgba(0,0,0,0.05) 1px, transparent 1px, transparent 3px),
    linear-gradient(162deg, #2F3E4D 0%, #19232E 32%, #0F1720 72%, #1E2B37 100%);
  border-radius:16px;padding:15px;
  box-shadow: inset 0 1px 0 rgba(255,255,255,0.28), inset 0 -2px 6px rgba(0,0,0,0.75);
}}
.screw{{position:absolute;width:14px;height:14px;line-height:0;filter:drop-shadow(0 1px 1px rgba(0,0,0,0.65));}}
.screw.tl{{left:8px;top:8px;}}.screw.tr{{right:8px;top:8px;}}.screw.bl{{left:8px;bottom:8px;}}.screw.br{{right:8px;bottom:8px;}}
.bezel{{
  position:relative;width:100%;height:100%;border-radius:10px;
  background:radial-gradient(ellipse at 50% 0%, #111F2B 0%, #0A131C 58%, #070E15 100%);
  border:1.5px solid #05090E;
  box-shadow:inset 0 5px 22px rgba(0,0,0,0.92), 0 1px 0 rgba(255,255,255,0.16);
  overflow:hidden;
}}
.glare{{
  position:absolute;inset:0;pointer-events:none;
  background:linear-gradient(124deg, rgba(255,255,255,0.075) 0%, rgba(255,255,255,0.018) 24%, transparent 43%, transparent 100%);
}}
.topbar{{
  display:flex;align-items:center;justify-content:space-between;
  padding:10px 20px 7px;border-bottom:1px solid rgba(148,179,204,0.16);
  background:linear-gradient(180deg, rgba(255,255,255,0.03) 0%, transparent 100%);
}}
.brand{{display:flex;align-items:center;gap:8px;color:#E3EEF6;font-size:10.5px;letter-spacing:1.35px;font-weight:700;text-transform:uppercase;}}
.led-dot{{width:7px;height:7px;border-radius:50%;background:#6EE7C8;box-shadow:0 0 8px rgba(110,231,200,0.85);}}
.unit-tag{{font-family:ui-monospace,Consolas,monospace;font-size:9.8px;color:#93AEC2;letter-spacing:0.45px;}}
.scale-wrap{{position:relative;width:770px;height:166px;display:block;}}
.readouts{{
  display:grid;grid-template-columns:1.15fr 0.96fr 1.15fr;gap:10px;
  padding:0 18px;margin-top:0;
  opacity:{0.18 + 0.82 * score_p:.3f};transform:translateY({(1 - score_p) * 6:.1f}px);
}}
.oled{{
  background:linear-gradient(180deg,#081018 0%,#0E1A25 100%);
  border:1px solid rgba(130,165,192,0.24);border-radius:7px;padding:6.5px 10px 7.5px;
  box-shadow:inset 0 2px 7px rgba(0,0,0,0.8);
}}
.oled.a{{border-color:rgba(255,190,99,0.52);}}
.oled.b{{border-color:rgba(110,231,200,0.58);}}
.oled.c{{border-color:rgba(148,163,184,0.34);}}
.oled-top{{display:flex;justify-content:space-between;align-items:baseline;margin-bottom:3px;}}
.dev{{font-size:11.5px;font-weight:700;letter-spacing:0.35px;color:#F1F6F7;}}
.dev span{{font-weight:500;color:#8EA7B9;font-size:9.8px;margin-left:3px;}}
.badge{{font-family:ui-monospace,Consolas,monospace;font-size:9px;font-weight:700;padding:1.5px 6px;border-radius:99px;letter-spacing:0.45px;}}
.badge.a{{background:rgba(255,190,99,0.16);color:#FFCE79;border:1px solid rgba(255,190,99,0.48);}}
.badge.b{{background:rgba(110,231,200,0.15);color:#71EFCF;border:1px solid rgba(110,231,200,0.52);}}
.badge.c{{background:rgba(148,163,184,0.14);color:#CBD5E1;border:1px solid rgba(148,163,184,0.34);}}
.score-row{{display:flex;align-items:baseline;gap:7px;margin-bottom:4.5px;}}
.big-score{{font-family:ui-monospace,Consolas,monospace;font-size:19px;font-weight:700;color:#F3FAFF;line-height:1;}}
.big-score .denom{{font-size:11px;color:#8EA7B9;font-weight:600;}}
.sep{{width:1px;height:12px;background:rgba(148,179,204,0.28);align-self:center;}}
.sub-meta{{font-family:ui-monospace,Consolas,monospace;font-size:9.6px;color:#A1B7C8;letter-spacing:0.1px;}}
.bar-track{{height:5px;border-radius:3px;background:#162330;overflow:hidden;border:1px solid rgba(255,255,255,0.06);}}
.bar-fill.a{{height:100%;width:{bar_a:.1f}%;background:linear-gradient(90deg,#D9822B,#FFCE79);box-shadow:0 0 8px rgba(255,190,99,0.55);}}
.bar-fill.c{{height:100%;width:{bar_c:.1f}%;background:linear-gradient(90deg,#64748B,#A0B0C4);}}
.bar-fill.b{{height:100%;width:{max(2.0, bar_b):.1f}%;background:#71EFCF;opacity:{0.48 if score_p > 0.1 else 0.1};}}
.annunciator{{
  margin:8px 18px 0;height:36px;border-radius:7px;
  display:flex;align-items:center;justify-content:space-between;padding:0 14px;
  background:linear-gradient(180deg,#0A2928 0%,#061B1B 100%);
  border:1.5px solid rgba(113,239,207,{0.20 + 0.56 * rec_p:.3f});
  box-shadow:0 0 {round(16 * rec_p)}px rgba(113,239,207,{0.16 * rec_p:.3f}), inset 0 1px 0 rgba(255,255,255,0.09);
  opacity:{0.22 + 0.78 * rec_p:.3f};
}}
.ann-left{{display:flex;align-items:center;gap:10px;}}
.lamp{{width:9.5px;height:9.5px;border-radius:50%;background:#71EFCF;box-shadow:0 0 {round(10 * rec_p)}px #71EFCF;}}
.ann-title{{font-size:12.6px;font-weight:700;color:#F3FAFF;letter-spacing:0.2px;}}
.ann-title b{{color:#71EFCF;}}
.ann-right{{font-family:ui-monospace,Consolas,monospace;font-size:10px;color:#B8DBD6;letter-spacing:0.35px;}}
</style></head><body>
<div class="chassis">
  <div class="screw tl">{screw_svg}</div>
  <div class="screw tr">{screw_svg}</div>
  <div class="screw bl">{screw_svg}</div>
  <div class="screw br">{screw_svg}</div>
  <div class="bezel">
    <div class="topbar">
      <div class="brand"><div class="led-dot"></div>Synthetic replay &bull; battery temperature</div>
      <div class="unit-tag">CSI-V1 / RANK_POLICY_2 &nbsp;&middot;&nbsp; D: 74%, NO TEMP (EXCLUDED)</div>
    </div>
    <svg class="scale-wrap" viewBox="0 0 770 166" width="770" height="166">
      <defs>
        <linearGradient id="frostBand" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#38BDF8" stop-opacity="{frost_glow:.2f}"/>
          <stop offset="100%" stop-color="#F59E0B" stop-opacity="0.16"/>
        </linearGradient>
        <linearGradient id="warmBand" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#0D9488" stop-opacity="0.14"/>
          <stop offset="100%" stop-color="#2DD4BF" stop-opacity="0.30"/>
        </linearGradient>
        <radialGradient id="glowA" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFCE79" stop-opacity="0.55"/>
          <stop offset="100%" stop-color="#FFCE79" stop-opacity="0"/>
        </radialGradient>
        <radialGradient id="glowB" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#71EFCF" stop-opacity="0.55"/>
          <stop offset="100%" stop-color="#71EFCF" stop-opacity="0"/>
        </radialGradient>
        <filter id="drop" x="-30%" y="-30%" width="160%" height="160%">
          <feDropShadow dx="1" dy="2.5" stdDeviation="2.2" flood-color="#000000" flood-opacity="0.72"/>
        </filter>
      </defs>

      <!-- Subtle engraved background calibration lines -->
      <line x1="54" y1="104" x2="746" y2="104" stroke="rgba(255,255,255,0.06)" stroke-width="0.75"/>

      <!-- Zone caption strips -->
      <rect x="54" y="98" width="{temp_to_x(5) - 54:.1f}" height="12" rx="2" fill="url(#frostBand)"/>
      <rect x="{temp_to_x(5):.1f}" y="98" width="{temp_to_x(15) - temp_to_x(5):.1f}" height="12" fill="rgba(148,163,184,0.12)"/>
      <rect x="{temp_to_x(15):.1f}" y="98" width="{746 - temp_to_x(15):.1f}" height="12" rx="2" fill="url(#warmBand)"/>
      <text x="56" y="91" fill="#7DD3FC" font-size="9.2" font-weight="700" letter-spacing="0.8" font-family="ui-monospace,Consolas,monospace">COLD ZONE (&le;5&thinsp;&deg;C)</text>
      <text x="{(temp_to_x(5)+temp_to_x(15))/2:.1f}" y="91" text-anchor="middle" fill="#8FA3B6" font-size="9.2" font-weight="600" letter-spacing="0.8" font-family="ui-monospace,Consolas,monospace">COOL</text>
      <text x="744" y="91" text-anchor="end" fill="#71EFCF" font-size="9.2" font-weight="700" letter-spacing="0.8" font-family="ui-monospace,Consolas,monospace">STEADY ZONE (&ge;15&thinsp;&deg;C)</text>

      <!-- Machined recessed track -->
      <rect x="52" y="111" width="696" height="4.5" rx="2.2" fill="#04080C" stroke="rgba(255,255,255,0.12)" stroke-width="0.6"/>
      {''.join(ticks_svg)}

      <!-- Soft indicator halos on the track -->
      <circle cx="{xa:.1f}" cy="113" r="14" fill="url(#glowA)"/>
      <circle cx="{xb:.1f}" cy="113" r="14" fill="url(#glowB)"/>

      <!-- Candidate C tick (3rd candidate in RANK_POLICY_2) with crisp elbow leader -->
      <g filter="url(#drop)">
        <polyline points="{xc:.1f},113 {xc:.1f},69 {c_card_cx:.1f},69 {c_card_cx:.1f},54"
                  fill="none" stroke="#94A3B8" stroke-width="1.5" stroke-dasharray="3 2"/>
        <circle cx="{xc:.1f}" cy="113" r="4.5" fill="#CBD5E1" stroke="#0B131C" stroke-width="1.5"/>
        <rect x="{c_card_cx - 68:.1f}" y="14" width="136" height="40" rx="6" fill="#162330" stroke="#7A8CA0" stroke-width="1.25"/>
        <text x="{c_card_cx:.1f}" y="30.5" text-anchor="middle" fill="#E8EEF4" font-size="11.5" font-weight="700" font-family="ui-monospace,Consolas,monospace">C &middot; 8.0&thinsp;&deg;C</text>
        <text x="{c_card_cx:.1f}" y="45" text-anchor="middle" fill="#A5B6C8" font-size="9.2" font-family="ui-monospace,Consolas,monospace">82% charge &bull; limited</text>
      </g>

      <!-- Needle A (3.0°C / 34% / cooling) -->
      <g filter="url(#drop)">
        <polygon points="{xa:.1f},112 {xa-5.2:.1f},62 {xa+5.2:.1f},62" fill="#FFBE63"/>
        <line x1="{xa:.1f}" y1="56" x2="{xa:.1f}" y2="128" stroke="#FFCE79" stroke-width="2.2"/>
        <circle cx="{xa:.1f}" cy="113" r="6" fill="#FFCE79" stroke="#1E1408" stroke-width="2"/>
        <circle cx="{xa:.1f}" cy="113" r="2" fill="#2A1D0B"/>
        <rect x="{xa - 69:.1f}" y="12" width="138" height="44" rx="7" fill="#2A1E11" stroke="#FFBE63" stroke-width="1.6"/>
        <text x="{xa:.1f}" y="30" text-anchor="middle" fill="#FFCE79" font-size="13" font-weight="800" font-family="ui-monospace,Consolas,monospace">A &middot; 3.0&thinsp;&deg;C</text>
        <text x="{xa:.1f}" y="46" text-anchor="middle" fill="#FFE8C2" font-size="9.8" font-family="ui-monospace,Consolas,monospace">34% charge &bull; cooling</text>
      </g>

      <!-- Needle B (18.0°C / 48% / steady) -->
      <g filter="url(#drop)">
        <polygon points="{xb:.1f},112 {xb-5.2:.1f},62 {xb+5.2:.1f},62" fill="#71EFCF"/>
        <line x1="{xb:.1f}" y1="56" x2="{xb:.1f}" y2="128" stroke="#71EFCF" stroke-width="2.2"/>
        <circle cx="{xb:.1f}" cy="113" r="6" fill="#71EFCF" stroke="#06221F" stroke-width="2"/>
        <circle cx="{xb:.1f}" cy="113" r="2" fill="#06221F"/>
        <rect x="{xb - 69:.1f}" y="12" width="138" height="44" rx="7" fill="#0B2C2B" stroke="#71EFCF" stroke-width="1.6"/>
        <text x="{xb:.1f}" y="30" text-anchor="middle" fill="#71EFCF" font-size="13" font-weight="800" font-family="ui-monospace,Consolas,monospace">B &middot; 18.0&thinsp;&deg;C</text>
        <text x="{xb:.1f}" y="46" text-anchor="middle" fill="#D5FAF0" font-size="9.8" font-family="ui-monospace,Consolas,monospace">48% charge &bull; steady</text>
      </g>
    </svg>

    <div class="readouts">
      <div class="oled a">
        <div class="oled-top"><div class="dev">A <span>Creator</span></div><div class="badge a">ELEVATED</div></div>
        <div class="score-row">
          <div class="big-score">60<span class="denom">/100</span></div>
          <div class="sep"></div>
          <div class="sub-meta">&minus;2.2&thinsp;&deg;C/65s &middot; &minus;140&thinsp;mV</div>
        </div>
        <div class="bar-track"><div class="bar-fill a"></div></div>
      </div>
      <div class="oled c">
        <div class="oled-top"><div class="dev">C <span>3rd candidate</span></div><div class="badge c">LIMITED</div></div>
        <div class="score-row">
          <div class="big-score">15<span class="denom">/100</span></div>
          <div class="sep"></div>
          <div class="sub-meta">U=0.685 &middot; 1 sample</div>
        </div>
        <div class="bar-track"><div class="bar-fill c"></div></div>
      </div>
      <div class="oled b">
        <div class="oled-top"><div class="dev">B <span>Companion</span></div><div class="badge b">NORMAL</div></div>
        <div class="score-row">
          <div class="big-score">0<span class="denom">/100</span></div>
          <div class="sep"></div>
          <div class="sub-meta">U=0.793 &middot; 3920&thinsp;mV</div>
        </div>
        <div class="bar-track"><div class="bar-fill b"></div></div>
      </div>
    </div>

    <div class="annunciator">
      <div class="ann-left"><div class="lamp"></div><div class="ann-title">Suggested coordinator: <b>Phone B</b> &nbsp;&middot;&nbsp; advisory only</div></div>
      <div class="ann-right">GROUP DECIDES &nbsp;|&nbsp; &Delta;U = +0.108 (&ge; 0.10)</div>
    </div>
    <div class="glare"></div>
  </div>
</div>
</body></html>"""


# ---------------------------------------------------------------------------
# SCENE 2: AWS ENGINEERING BLUEPRINT CUTAWAY (800 x 480)
# ---------------------------------------------------------------------------
def blueprint_html(t: float) -> str:
    """t in [0, 11.5] seconds.
    0.0–2.6s: Creator opt-in latch flips ON + Cognito issues JWT access token + 1.55s hold
    2.6–5.25s: API Gateway barrier arm opens -> Lambda checks owner, device proof, prev rev + 1.5s hold
    5.25–7.65s: DynamoDB ledger brackets ciphertext envelope + head/count atomic commit + 1.7s hold
    7.65–11.5s: Time cut inset -> Later after deletion request -> EventBridge -> Cleanup Lambda -> Cleared + 2.65s hold
    """
    p_opt = ease_smooth((t - 0.25) / 0.48)
    p_cog = ease_smooth((t - 0.55) / 0.50)
    p_gw = ease_smooth((t - 2.60) / 0.50)
    p_chk1 = ease_smooth((t - 3.05) / 0.30)
    p_chk2 = ease_smooth((t - 3.35) / 0.30)
    p_chk3 = ease_smooth((t - 3.65) / 0.30)
    p_db = ease_smooth((t - 5.25) / 0.68)
    p_ev = ease_smooth((t - 7.65) / 0.35)
    p_cln = ease_smooth((t - 8.00) / 0.35)
    p_del = ease_smooth((t - 8.35) / 0.52)

    def lamp_style(p: float, color: str = "#087975") -> str:
        return f"background:{color};box-shadow:0 0 {round(10 * p)}px {color};opacity:{0.25 + 0.75 * p:.2f};"

    check_svg_on = (
        '<svg viewBox="0 0 12 12" width="11" height="11">'
        '<polyline points="2,6.4 4.8,9.2 10,3" fill="none" stroke="#087975" '
        'stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>'
    )
    check_svg_off = (
        '<svg viewBox="0 0 12 12" width="11" height="11">'
        '<circle cx="6" cy="6" r="2" fill="#8AA5BB"/></svg>'
    )
    lock_svg = (
        '<svg viewBox="0 0 14 14" width="12" height="12" style="vertical-align:-2px;margin-right:3px;">'
        '<path d="M4.2,6.2 V4.4 a2.8,2.8 0 0 1 5.6,0 V6.2" fill="none" stroke="#1C3E5C" stroke-width="1.5"/>'
        '<rect x="2.6" y="6" width="8.8" height="6.4" rx="1.4" fill="#D99B29" stroke="#1C3E5C" stroke-width="1.1"/>'
        '<circle cx="7" cy="9.2" r="0.95" fill="#1C3E5C"/></svg>'
    )
    env_svg = (
        '<svg viewBox="0 0 14 12" width="12" height="10" style="vertical-align:-1px;margin-right:3px;">'
        '<rect x="1" y="1.5" width="12" height="9" rx="1.2" fill="#DCECF6" stroke="#1C3E5C" stroke-width="1.2"/>'
        '<polyline points="1.4,2 7,6.6 12.6,2" fill="none" stroke="#1C3E5C" stroke-width="1.1"/></svg>'
    )

    arm_deg = -18.5 * p_gw
    gate_col = "#087975" if p_gw > 0.45 else "#9A5D06"

    return f"""<!doctype html><html><head><meta charset="utf-8"><style>
*{{box-sizing:border-box;margin:0;padding:0;}}
html,body{{width:800px;height:480px;overflow:hidden;background:#DCE9F4;
  font-family:'Segoe UI',system-ui,-apple-system,sans-serif;color:#10283D;}}
.sheet{{
  position:relative;width:800px;height:480px;
  background:
    linear-gradient(to right, rgba(46,98,142,0.085) 1px, transparent 1px),
    linear-gradient(to bottom, rgba(46,98,142,0.085) 1px, transparent 1px),
    linear-gradient(to right, rgba(46,98,142,0.16) 1px, transparent 1px),
    linear-gradient(to bottom, rgba(46,98,142,0.16) 1px, transparent 1px),
    radial-gradient(ellipse at 26% 12%, #F6FAFE 0%, #E7F1F8 58%, #D8E7F3 100%);
  background-size: 16px 16px, 16px 16px, 80px 80px, 80px 80px, 100% 100%;
  box-shadow:inset 0 0 0 2px #2A4D6C;
}}
.frame-inner{{
  position:absolute;inset:8px;border:1px solid rgba(42,77,108,0.34);pointer-events:none;
}}
.corner-mark{{position:absolute;width:11px;height:11px;border-color:#2A4D6C;border-style:solid;pointer-events:none;}}
.cm1{{left:4px;top:4px;border-width:2px 0 0 2px;}}.cm2{{right:4px;top:4px;border-width:2px 2px 0 0;}}
.cm3{{left:4px;bottom:4px;border-width:0 0 2px 2px;}}.cm4{{right:4px;bottom:4px;border-width:0 2px 2px 0;}}

.hdr{{
  position:absolute;left:22px;right:22px;top:15px;
  display:flex;justify-content:space-between;align-items:flex-start;
  border-bottom:1.5px solid #2A4D6C;padding-bottom:6px;
}}
.hdr-title{{font-size:15px;font-weight:800;letter-spacing:0.35px;color:#0E2840;}}
.hdr-sub{{font-size:9.8px;color:#3E607E;font-family:ui-monospace,Consolas,monospace;margin-top:2px;letter-spacing:0.2px;}}
.pill-ill{{font-family:ui-monospace,Consolas,monospace;font-size:9.2px;font-weight:700;letter-spacing:0.65px;
  color:#0E2840;background:#D6E8F6;border:1.5px solid #2A4D6C;padding:3px 9px;border-radius:3px;}}

/* Top elevated Cognito wing (clearly separate from storage!) */
.cognito-wing{{
  position:absolute;left:184px;top:70px;width:276px;height:70px;
  background:linear-gradient(180deg,#FFFFFF 0%,#F5F9FC 100%);
  border:1.5px solid #2A4D6C;border-radius:5px;
  box-shadow:5px 5px 0 rgba(16,40,61,0.13);
  padding:10px 13px 8px;opacity:{0.50 + 0.50 * p_cog:.3f};
}}
.wing-tab{{position:absolute;top:-11px;left:10px;background:#10283D;color:#F1F6F7;
  font-family:ui-monospace,Consolas,monospace;font-size:8.6px;font-weight:700;padding:1.8px 7px;border-radius:2px;letter-spacing:0.55px;}}
.cog-row{{display:flex;align-items:center;justify-content:space-between;margin-top:4px;}}
.cog-name{{font-size:13px;font-weight:800;color:#10283D;}}
.cog-note{{font-size:9.6px;color:#4B6C88;margin-top:1px;}}
.jwt-chip{{
  background:#FFF3DC;border:1.5px solid #C27B15;color:#7A4900;border-radius:4px;
  padding:4px 8px;font-family:ui-monospace,Consolas,monospace;font-size:9.2px;font-weight:700;
  opacity:{p_cog:.3f};transform:translateY({(1 - p_cog) * -5:.1f}px);
  box-shadow:2px 2px 0 rgba(194,123,21,0.18);
}}

/* Left opt-in latch */
.optin{{
  position:absolute;left:22px;top:174px;width:128px;height:142px;
  background:linear-gradient(180deg,#FFFDF7 0%,#FFF7E6 100%);
  border:1.5px solid #C27B15;border-radius:5px;
  box-shadow:4px 4px 0 rgba(16,40,61,0.12);padding:10px 10px 9px;
  opacity:{0.60 + 0.40 * p_opt:.3f};
}}
.latch-hdr{{font-family:ui-monospace,Consolas,monospace;font-size:8.8px;font-weight:800;color:#9A5D06;letter-spacing:0.45px;text-transform:uppercase;}}
.toggle-row{{display:flex;align-items:center;gap:6px;margin:8px 0 7px;}}
.toggle{{width:42px;height:19px;border-radius:99px;background:{'#087975' if p_opt > 0.45 else '#8A9AA8'};position:relative;box-shadow:inset 0 1px 3px rgba(0,0,0,0.3);}}
.toggle::after{{content:'';position:absolute;top:2.5px;left:{2.5 + 22.0 * p_opt:.1f}px;width:14px;height:14px;border-radius:50%;background:#FFFFFF;box-shadow:0 1px 2px rgba(0,0,0,0.32);}}
.toggle-state{{font-family:ui-monospace,Consolas,monospace;font-size:9px;font-weight:800;color:{'#087975' if p_opt > 0.45 else '#6A7B89'};}}
.opt-copy{{font-size:10.5px;line-height:1.32;color:#3E2D13;font-weight:700;}}
.opt-sub{{font-size:8.8px;line-height:1.35;color:#7B6139;margin-top:6px;padding-top:5px;border-top:1px dashed rgba(194,123,21,0.4);font-family:ui-monospace,Consolas,monospace;}}

/* Foreground main cutaway bays */
.main-bay{{
  position:absolute;top:164px;height:164px;border-radius:5px;
  background:linear-gradient(180deg,#FFFFFF 0%,#F2F7FB 100%);
  border:2px solid #1C3E5C;
  box-shadow:6px 6px 0 rgba(16,40,61,0.17);
}}
.bay-gw{{left:174px;width:142px;padding:11px 10px;border-color:{'#087975' if p_gw > 0.3 else '#1C3E5C'};}}
.bay-lam{{left:340px;width:206px;padding:11px 11px;border-color:{'#087975' if p_chk3 > 0.3 else '#1C3E5C'};}}
.bay-db{{left:570px;width:208px;padding:11px 11px;border-color:{'#087975' if p_db > 0.5 else '#1C3E5C'};}}
.bay-label{{font-family:ui-monospace,Consolas,monospace;font-size:8.8px;font-weight:700;color:#456886;letter-spacing:0.6px;display:flex;justify-content:space-between;align-items:center;}}
.bay-lamp{{width:8px;height:8px;border-radius:50%;}}
.bay-title{{font-size:13.5px;font-weight:800;color:#0E2840;margin:2px 0 8px;}}

/* Mechanical SVG barrier gate inside API Gateway */
.gate-visual{{
  height:92px;border:1.5px dashed #5B7D9A;border-radius:4px;background:#E8F2F9;
  display:flex;flex-direction:column;align-items:center;justify-content:space-between;
  padding:5px 6px 6px;
}}
.gate-txt{{font-family:ui-monospace,Consolas,monospace;font-size:9.3px;font-weight:800;color:{gate_col};line-height:1.15;}}
.gate-sub{{font-size:8.2px;color:#52738F;font-family:ui-monospace,Consolas,monospace;}}

.checks{{display:flex;flex-direction:column;gap:6px;margin-top:4px;}}
.chk{{
  display:flex;align-items:center;justify-content:space-between;
  padding:5.5px 8px;border-radius:4px;background:#E9F2F8;border:1px solid #B5CADE;
  font-family:ui-monospace,Consolas,monospace;font-size:9.6px;font-weight:700;color:#284B68;
}}
.chk.on1{{background:rgba(8,121,117,{0.13 * p_chk1:.2f});border-color:rgba(8,121,117,{0.3 + 0.65 * p_chk1:.2f});color:{'#065350' if p_chk1>0.5 else '#52738F'};}}
.chk.on2{{background:rgba(8,121,117,{0.13 * p_chk2:.2f});border-color:rgba(8,121,117,{0.3 + 0.65 * p_chk2:.2f});color:{'#065350' if p_chk2>0.5 else '#52738F'};}}
.chk.on3{{background:rgba(8,121,117,{0.13 * p_chk3:.2f});border-color:rgba(8,121,117,{0.3 + 0.65 * p_chk3:.2f});color:{'#065350' if p_chk3>0.5 else '#52738F'};}}

/* Miniature DynamoDB Ledger */
.ledger{{
  position:relative;border:1.5px solid #2A4D6C;border-radius:4px;background:#F8FBFE;
  padding:6px 7px;margin-top:2px;
}}
.row{{
  display:flex;align-items:center;justify-content:space-between;padding:5px 6px;border-radius:3px;
  background:#E7F2F6;border:1px solid #9EC0D4;margin-bottom:5px;
  font-family:ui-monospace,Consolas,monospace;font-size:8.7px;font-weight:700;color:#10283D;
}}
.row.dim{{opacity:{1.0 - 0.85 * p_del:.2f};text-decoration:{'line-through' if p_del > 0.6 else 'none'};}}
.brace-tag{{
  font-family:ui-monospace,Consolas,monospace;font-size:8.2px;font-weight:800;letter-spacing:0.45px;
  text-align:center;color:#FFFFFF;background:#087975;border-radius:3px;padding:3.5px 6px;
  opacity:{p_db * (1.0 - 0.45 * p_del):.2f};
}}
.no-plain{{font-size:8.2px;color:#4C6D88;margin-top:6px;font-family:ui-monospace,Consolas,monospace;text-align:center;line-height:1.25;white-space:nowrap;}}

/* Bottom Time-Cut Branch (explicit positions aligned with SVG arrows) */
.timecut{{
  position:absolute;left:22px;top:364px;width:756px;height:82px;
  background:rgba(247,251,254,0.90);border:1.5px dashed {'#087975' if p_ev > 0.4 else '#3F6382'};border-radius:5px;
  opacity:{0.48 + 0.52 * p_ev:.3f};
}}
.tc-tab{{
  position:absolute;top:-11px;left:12px;background:{'#0B5E5B' if p_ev > 0.4 else '#3E556B'};color:#F3F8FC;
  font-family:ui-monospace,Consolas,monospace;font-size:8.8px;font-weight:700;padding:1.8px 8px;border-radius:2px;letter-spacing:0.5px;
}}
.tc-node{{
  position:absolute;top:17px;height:49px;
  background:#FFFFFF;border:1.5px solid #2A4D6C;border-radius:4px;padding:7px 11px;
  box-shadow:3px 3px 0 rgba(16,40,61,0.11);
}}
.tc-n1{{left:16px;width:196px;border-color:{'#087975' if p_ev > 0.5 else '#2A4D6C'};background:{'#F2FAF9' if p_ev > 0.5 else '#FFFFFF'};}}
.tc-n2{{left:266px;width:196px;border-color:{'#087975' if p_cln > 0.5 else '#2A4D6C'};background:{'#F2FAF9' if p_cln > 0.5 else '#FFFFFF'};}}
.tc-n3{{
  left:516px;width:222px;
  border:1.5px solid {'#087975' if p_del > 0.5 else '#6F8DA6'};
  background:{'#E6F7F5' if p_del > 0.5 else '#F1F6FA'};
}}
.tc-title{{font-size:11.2px;font-weight:800;color:#0E2840;}}
.tc-sub{{font-size:9px;color:#4B6C88;font-family:ui-monospace,Consolas,monospace;margin-top:2px;}}

.footer-tb{{
  position:absolute;left:22px;right:22px;bottom:10px;
  display:flex;justify-content:space-between;
  font-family:ui-monospace,Consolas,monospace;font-size:8.8px;color:#3E607E;letter-spacing:0.45px;
}}
</style></head><body>
<div class="sheet">
  <div class="frame-inner"></div>
  <div class="corner-mark cm1"></div><div class="corner-mark cm2"></div>
  <div class="corner-mark cm3"></div><div class="corner-mark cm4"></div>

  <div class="hdr">
    <div>
      <div class="hdr-title">AWS Encrypted Backup &amp; Cleanup &mdash; Engineering Cutaway</div>
      <div class="hdr-sub">NO PLAINTEXT ROUTE, CONTACTS, OR COORDINATES STORED ON SERVER &middot; AP-SOUTH-1</div>
    </div>
    <div class="pill-ill">ARCHITECTURE WALKTHROUGH &middot; ILLUSTRATIVE</div>
  </div>

  <!-- Connector SVGs aligned pixel-for-pixel with DOM boxes -->
  <svg viewBox="0 0 800 480" width="800" height="480" style="position:absolute;inset:0;pointer-events:none;">
    <defs>
      <marker id="ar" markerWidth="7" markerHeight="7" refX="6" refY="3.5" orient="auto"><polygon points="0 0, 7 3.5, 0 7" fill="#1C3E5C"/></marker>
      <marker id="at" markerWidth="7" markerHeight="7" refX="6" refY="3.5" orient="auto"><polygon points="0 0, 7 3.5, 0 7" fill="#087975"/></marker>
      <marker id="ag" markerWidth="7" markerHeight="7" refX="6" refY="3.5" orient="auto"><polygon points="0 0, 7 3.5, 0 7" fill="#3F6382"/></marker>
    </defs>

    <!-- Cognito token wire down to API Gateway -->
    <path d="M245 140 V162" stroke="#C27B15" stroke-width="2" stroke-dasharray="4 3" marker-end="url(#ar)"/>
    <text x="254" y="155" fill="#7A4900" font-size="8.6" font-weight="700" font-family="ui-monospace,Consolas,monospace">JWT only (no route data)</text>

    <!-- Explicit visual separation note between Auth plane and Storage -->
    <path d="M460 105 H674 V162" fill="none" stroke="#8FA8BD" stroke-width="1.3" stroke-dasharray="3 4"/>
    <rect x="524" y="95" width="112" height="19" rx="3" fill="#EDF4FA" stroke="#8FA8BD" stroke-width="1"/>
    <text x="580" y="108" text-anchor="middle" fill="#4B6982" font-size="8.2" font-weight="700" font-family="ui-monospace,Consolas,monospace">NO STORAGE PATH</text>
    <line x1="567" y1="122" x2="593" y2="122" stroke="#9AAFC0" stroke-width="1"/>
    <circle cx="580" cy="122" r="7" fill="#EDF4FA" stroke="#B45309" stroke-width="1.3"/>
    <line x1="575.5" y1="126.5" x2="584.5" y2="117.5" stroke="#B45309" stroke-width="1.3"/>

    <!-- Opt-in -> API Gateway -> API Lambda -> DynamoDB -->
    <path d="M150 245 H172" stroke="#087975" stroke-width="2.2" marker-end="url(#at)"/>
    <path d="M316 245 H338" stroke="#1C3E5C" stroke-width="2.2" marker-end="url(#ar)"/>
    <path d="M546 245 H568" stroke="#087975" stroke-width="2.2" marker-end="url(#at)"/>

    <!-- Broken time-cut drafting line linking Cleanup target back up to DynamoDB row -->
    <path d="M649 381 V355" stroke="#3F6382" stroke-width="1.6" stroke-dasharray="3 3"/>
    <path d="M649 343 V330" stroke="#3F6382" stroke-width="1.6" stroke-dasharray="3 3" marker-end="url(#ag)"/>
    <!-- Drafting double-slash break symbol -->
    <line x1="642" y1="353" x2="656" y2="348" stroke="#3F6382" stroke-width="1.6"/>
    <line x1="642" y1="348" x2="656" y2="343" stroke="#3F6382" stroke-width="1.6"/>
    <text x="634" y="349" text-anchor="end" fill="#466782" font-size="7.9" font-weight="700" font-family="ui-monospace,Consolas,monospace">separate later op</text>
  </svg>

  <!-- Cognito Wing (Elevated, separate from storage) -->
  <div class="cognito-wing">
    <div class="wing-tab">AUTH PLANE &middot; NOT A DATA STORE</div>
    <div class="cog-row">
      <div>
        <div class="cog-name">Amazon Cognito</div>
        <div class="cog-note">User Pool &middot; PKCE S256 &middot; scopes lp/*</div>
      </div>
      <div class="jwt-chip">JWT TOKEN</div>
    </div>
  </div>

  <!-- Creator opt-in inset -->
  <div class="optin">
    <div class="latch-hdr">Creator opt-in</div>
    <div class="toggle-row">
      <div class="toggle"></div>
      <span class="toggle-state">{'ON' if p_opt > 0.5 else 'OFF'}</span>
    </div>
    <div class="opt-copy">HTTPS upload<br>after consent</div>
    <div class="opt-sub">CloudRouteV1<br>encrypted on phone</div>
  </div>

  <!-- Bay 1: API Gateway -->
  <div class="main-bay bay-gw">
    <div class="bay-label"><span>01 &middot; ENTRY</span><span class="bay-lamp" style="{lamp_style(p_gw)}"></span></div>
    <div class="bay-title">API Gateway</div>
    <div class="gate-visual">
      <!-- Crisp mechanical swing barrier gate with pivot hinge & catch post -->
      <svg viewBox="0 0 112 46" width="112" height="46">
        <!-- Concrete base curb -->
        <line x1="6" y1="43" x2="106" y2="43" stroke="#8FA8BD" stroke-width="1.5"/>
        <!-- Left housing post -->
        <rect x="10" y="23" width="10" height="20" rx="1.5" fill="#1C3E5C"/>
        <!-- Right catch fork -->
        <rect x="92" y="29" width="7" height="14" rx="1.2" fill="#6F8DA6"/>
        <circle cx="95.5" cy="24" r="2.8" fill="{gate_col}" stroke="#FFFFFF" stroke-width="0.9"/>
        <!-- Pivoting barrier arm around (15, 29) — stays cleanly inside frame -->
        <g transform="rotate({arm_deg:.1f} 15 29)">
          <rect x="15" y="25.8" width="76" height="6.4" rx="2" fill="#1C3E5C" stroke="#0E2840" stroke-width="0.8"/>
          <rect x="29" y="26.5" width="8.5" height="5" fill="#F3F8FC" opacity="0.92"/>
          <rect x="47" y="26.5" width="8.5" height="5" fill="#F3F8FC" opacity="0.92"/>
          <rect x="65" y="26.5" width="8.5" height="5" fill="#F3F8FC" opacity="0.92"/>
        </g>
        <!-- Hinge pivot pin on top -->
        <circle cx="15" cy="29" r="4" fill="#F3F8FC" stroke="#1C3E5C" stroke-width="1.7"/>
        <circle cx="15" cy="29" r="1.3" fill="#087975"/>
      </svg>
      <div style="text-align:center;">
        <div class="gate-txt">{'JWT ACCEPTED' if p_gw > 0.5 else 'VALIDATES JWT'}</div>
        <div class="gate-sub">HTTP API &bull; TLS 1.3</div>
      </div>
    </div>
  </div>

  <!-- Bay 2: API Lambda -->
  <div class="main-bay bay-lam">
    <div class="bay-label"><span>02 &middot; VERIFY</span><span class="bay-lamp" style="{lamp_style(p_chk3)}"></span></div>
    <div class="bay-title">API Lambda</div>
    <div class="checks">
      <div class="chk on1"><span>owner (sub match)</span>{check_svg_on if p_chk1 > 0.5 else check_svg_off}</div>
      <div class="chk on2"><span>device proof (ECDSA)</span>{check_svg_on if p_chk2 > 0.5 else check_svg_off}</div>
      <div class="chk on3"><span>previous revision</span>{check_svg_on if p_chk3 > 0.5 else check_svg_off}</div>
    </div>
  </div>

  <!-- Bay 3: DynamoDB Ledger -->
  <div class="main-bay bay-db">
    <div class="bay-label"><span>03 &middot; LEDGER</span><span class="bay-lamp" style="{lamp_style(p_db)}"></span></div>
    <div class="bay-title">DynamoDB</div>
    <div class="ledger">
      <div class="row dim"><span>{lock_svg}{env_svg}Envelope</span><span>CIPHERTEXT</span></div>
      <div class="row dim"><span>Head &amp; count</span><span>rev 2 &middot; n=2</span></div>
      <div class="brace-tag">{'DELETED &middot; VERIFIED' if p_del > 0.7 else ('COMMITTED TOGETHER' if p_db > 0.55 else 'ATOMIC TRANSACTION')}</div>
    </div>
    <div class="no-plain">Ciphertext only &middot; no plaintext</div>
  </div>

  <!-- Bottom Time-Cut Branch (Deletion) -->
  <div class="timecut">
    <svg viewBox="0 0 756 82" width="756" height="82" style="position:absolute;inset:0;pointer-events:none;">
      <defs>
        <marker id="ag2" markerWidth="7" markerHeight="7" refX="6" refY="3.5" orient="auto"><polygon points="0 0, 7 3.5, 0 7" fill="#3F6382"/></marker>
        <marker id="at2" markerWidth="7" markerHeight="7" refX="6" refY="3.5" orient="auto"><polygon points="0 0, 7 3.5, 0 7" fill="#087975"/></marker>
      </defs>
      <path d="M212 42 H264" stroke="#3F6382" stroke-width="2.1" marker-end="url(#ag2)"/>
      <path d="M462 42 H514" stroke="#087975" stroke-width="2.1" marker-end="url(#at2)"/>
    </svg>
    <div class="tc-tab">LATER &bull; AFTER SIGNED DELETION REQUEST (TIME CUT)</div>
    <div class="tc-node tc-n1">
      <div class="tc-title">EventBridge Scheduler</div>
      <div class="tc-sub">Periodic TTL purge trigger</div>
    </div>
    <div class="tc-node tc-n2">
      <div class="tc-title">Cleanup Lambda</div>
      <div class="tc-sub">Purges ciphertext rows</div>
    </div>
    <div class="tc-node tc-n3">
      <div class="tc-title" style="color:{'#065350' if p_del > 0.5 else '#426078'};">{'Encrypted row cleared' if p_del > 0.5 else 'Row cleared after tick'}</div>
      <div class="tc-sub">{'Content closed &middot; verified' if p_del > 0.5 else 'Access closed on delete request'}</div>
    </div>
  </div>

  <div class="footer-tb">
    <span>CH. 02 &middot; LASTPULSE CLOUD CONTRACT 1.2.0</span>
    <span>SHEET 3 OF 4 &middot; SCALE NTS &middot; CLEANUP SEPARATE FROM UPLOAD</span>
  </div>
</div>
</body></html>"""


# ---------------------------------------------------------------------------
# SCENE 3: RESTORED TOPOGRAPHIC FIELD NOTE (800 x 440)
# ---------------------------------------------------------------------------
def fieldnote_html(t: float) -> str:
    """t in [0, 9.1] seconds.
    0.0–1.8s: Folded cream route sheet + vellum slip ('Creator signed in', 'Recovery code entered locally')
    1.8–3.2s: Local verification ticks complete + sheet unfolds flat
    3.2–5.2s: Graphite pencil traces smooth cubic-Bezier route to 'North Gate · Rev 2'
    5.6–9.1s: Distressed teal-slate inked 'READ ONLY' rubber stamp lands & holds calmly 3.0s
    """
    p_verify = ease_smooth((t - 1.85) / 0.55)
    p_unfold = ease_smooth((t - 2.40) / 0.80)
    p_draw = ease_smooth((t - 3.20) / 1.90)
    p_park = ease_smooth((t - 5.10) / 0.35)
    p_stamp = ease_spring((t - 5.60) / 0.48) if t >= 5.60 else 0.0

    # Smooth 3-segment organic cubic Bezier trail curve (zero awkward unlabeled corners!)
    segs = [
        ((96, 294), (144, 260), (176, 240), (222, 238)),  # Trailhead -> Pine Fork
        ((222, 238), (274, 236), (314, 260), (368, 248)),  # Pine Fork -> Timber Bridge
        ((368, 248), (424, 236), (470, 200), (534, 198)),  # Timber Bridge -> North Gate
    ]
    trail_d = (
        "M 96 294 "
        "C 144 260, 176 240, 222 238 "
        "C 274 236, 314 260, 368 248 "
        "C 424 236, 470 200, 534 198"
    )
    total_len = 468.0
    dash_offset = total_len * (1.0 - p_draw)

    # Exact cubic Bezier point for pencil tip during drawing
    scaled = min(2.999, max(0.0, p_draw * len(segs)))
    si = int(scaled)
    su = scaled - si
    px, py = cubic_bezier(*segs[si], su)
    show_drawing_pencil = 0.03 < p_draw < 0.99

    stamp_scale = 1.60 - 0.60 * p_stamp if t >= 5.60 else 1.60
    stamp_opacity = min(1.0, p_stamp * 1.15) if t >= 5.60 else 0.0
    fold_shadow = 0.25 * (1.0 - 0.72 * p_unfold)

    tick_svg = (
        '<svg viewBox="0 0 12 12" width="9" height="9">'
        '<polyline points="2,6.4 4.8,9.2 10,3" fill="none" stroke="#FFFFFF" '
        'stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"/></svg>'
    )

    return f"""<!doctype html><html><head><meta charset="utf-8"><style>
*{{box-sizing:border-box;margin:0;padding:0;}}
html,body{{width:800px;height:440px;overflow:hidden;background:#231E1A;
  font-family:'Segoe UI',system-ui,-apple-system,sans-serif;}}
.desk{{
  position:relative;width:800px;height:440px;overflow:hidden;
  background:
    radial-gradient(ellipse at 48% 34%, rgba(255,229,190,0.11) 0%, rgba(255,229,190,0.03) 45%, transparent 72%),
    repeating-linear-gradient(6deg, rgba(255,255,255,0.011) 0px, rgba(255,255,255,0.011) 1.5px, transparent 1.5px, transparent 11px),
    linear-gradient(142deg, #352C24 0%, #241E19 52%, #191512 100%);
}}
.desk-grain{{
  position:absolute;inset:0;opacity:0.18;pointer-events:none;mix-blend-mode:soft-light;
}}
.sheet-shadow{{
  position:absolute;left:70px;top:36px;width:658px;height:376px;
  border-radius:3px;transform:rotate(-0.85deg);
  background:rgba(0,0,0,0.55);filter:blur(15px);
}}
.paper{{
  position:relative;left:64px;top:27px;width:660px;height:380px;
  border-radius:2.5px;transform:rotate(-0.85deg);overflow:hidden;
  background:
    radial-gradient(ellipse at 32% 22%, #FDF8EE 0%, #F5ECDC 58%, #E9DEC9 100%);
  border:1px solid #C8BBA6;
  box-shadow:inset 0 0 32px rgba(132,110,80,0.14), 0 1px 0 rgba(255,255,255,0.72);
}}
.paper-grain{{
  position:absolute;inset:0;opacity:0.24;pointer-events:none;mix-blend-mode:multiply;
}}
.crease{{
  position:absolute;left:0;right:0;top:186px;height:28px;pointer-events:none;
  background:linear-gradient(180deg, rgba(84,68,48,0) 0%, rgba(84,68,48,{fold_shadow:.2f}) 48%, rgba(255,255,255,{0.38*(1-0.6*p_unfold):.2f}) 52%, rgba(84,68,48,0) 100%);
}}
.sheet-header{{
  position:absolute;left:36px;right:36px;top:24px;display:flex;justify-content:space-between;align-items:flex-end;
  border-bottom:1.5px solid #3A4D5A;padding-bottom:8px;
}}
.doc-kicker{{font-family:ui-monospace,Consolas,monospace;font-size:9.3px;letter-spacing:1.25px;color:#526675;font-weight:700;}}
.doc-title{{font-family:Georgia,'Times New Roman',serif;font-size:25px;font-weight:700;color:#142838;letter-spacing:-0.3px;line-height:1.1;margin-top:2px;}}
.doc-rev{{font-family:ui-monospace,Consolas,monospace;font-size:11.6px;font-weight:700;color:#087975;text-align:right;letter-spacing:0.3px;}}
.doc-date{{font-family:ui-monospace,Consolas,monospace;font-size:9.3px;color:#6E6254;margin-top:2px;}}

/* Clipped translucent vellum snapshot slip with generous top margin for brass clip */
.slip{{
  position:absolute;left:40px;top:92px;width:244px;padding:24px 14px 12px 16px;
  background:linear-gradient(180deg, rgba(255,253,247,0.93) 0%, rgba(250,245,235,0.88) 100%);
  border:1px solid #B6A994;border-radius:2px;
  transform:rotate({-2.2 - 1.1 * p_unfold:.1f}deg) translateY({-3 * p_unfold:.1f}px);
  box-shadow:0 4px 11px rgba(34,26,18,0.17);
}}
.clip-svg{{position:absolute;left:18px;top:-15px;width:20px;height:38px;overflow:visible;
  filter:drop-shadow(1px 2px 2px rgba(24,18,12,0.32));}}
.slip-title{{font-family:ui-monospace,Consolas,monospace;font-size:8.4px;font-weight:800;letter-spacing:0.9px;color:#6A5D4D;text-transform:uppercase;margin-bottom:6px;}}
.req{{display:flex;align-items:center;gap:7px;font-size:10.9px;font-weight:600;color:#1C3140;margin-top:4px;}}
.tick{{display:inline-flex;align-items:center;justify-content:center;width:15px;height:15px;border-radius:50%;
  background:{'#087975' if p_verify > 0.5 else '#D3C9B7'};}}

.pencil-note{{
  position:absolute;right:40px;top:98px;width:205px;text-align:right;
  font-family:Georgia,serif;font-style:italic;font-size:11.6px;line-height:1.4;color:#55636D;
  opacity:{0.32 + 0.68 * p_verify:.2f};
}}

/* Distressed inked READ ONLY rubber stamp */
.stamp-wrap{{
  position:absolute;right:48px;bottom:56px;
  transform:rotate(-6.5deg) scale({stamp_scale:.3f});
  opacity:{stamp_opacity:.3f};
  mix-blend-mode:multiply;
  pointer-events:none;
}}

/* Bottom metadata margin note */
.margin-footer{{
  position:absolute;left:36px;right:36px;bottom:20px;display:flex;justify-content:space-between;align-items:center;
  border-top:1px solid #C2B6A1;padding-top:7px;
  font-family:ui-monospace,Consolas,monospace;font-size:9.2px;color:#5B5044;
}}

/* Resting cedar pencil beside right desk margin (glides in smoothly once drawing completes) */
.resting-pencil{{
  position:absolute;right:14px;top:114px;width:30px;height:212px;
  transform:translateX({(1.0 - p_park) * 18.0:.1f}px) rotate(5.5deg);pointer-events:none;
  opacity:{p_park:.2f};
  filter:drop-shadow(-4px 6px 5px rgba(0,0,0,0.48));
}}
</style></head><body>
<div class="desk">
  <svg class="desk-grain" width="800" height="440">
    <filter id="dgrain"><feTurbulence type="fractalNoise" baseFrequency="0.18 0.9" numOctaves="2" stitchTiles="stitch"/></filter>
    <rect width="100%" height="100%" filter="url(#dgrain)"/>
  </svg>

  <div class="sheet-shadow"></div>
  <div class="paper">
    <svg class="paper-grain" width="660" height="380">
      <filter id="fibers"><feTurbulence type="fractalNoise" baseFrequency="0.78" numOctaves="3" stitchTiles="stitch"/></filter>
      <rect width="100%" height="100%" filter="url(#fibers)" opacity="0.48"/>
    </svg>

    <!-- Corner registration ticks & unlabeled topographic contour lines -->
    <svg viewBox="0 0 660 380" width="660" height="380" style="position:absolute;inset:0;">
      <!-- Subtle drafting corner ticks -->
      <g stroke="#B8AC96" stroke-width="1">
        <path d="M18 18 H30 M18 18 V30"/>
        <path d="M642 18 H630 M642 18 V30"/>
        <path d="M18 362 H30 M18 362 V350"/>
        <path d="M642 362 H630 M642 362 V350"/>
      </g>

      <!-- Delicate artistic contour bands (unlabeled so zero fake elevations) -->
      <g fill="none" stroke="#D4C7B0" stroke-width="1.05" opacity="0.9">
        <path d="M-20 318 C115 270, 215 292, 330 232 C445 172, 558 202, 695 148"/>
        <path d="M-20 288 C104 244, 224 266, 344 206 C460 148, 566 178, 695 122"/>
        <path d="M-20 256 C118 214, 240 238, 360 178 C474 122, 578 152, 695 98"/>
        <path d="M35 352 C178 298, 298 318, 418 256 C528 198, 602 222, 698 188"/>
        <ellipse cx="534" cy="198" rx="70" ry="38" stroke-dasharray="3 3"/>
        <ellipse cx="534" cy="198" rx="44" ry="24"/>
      </g>

      <!-- Minimalist North Arrow in lower-left field margin -->
      <g transform="translate(54,230)" opacity="0.58">
        <line x1="0" y1="22" x2="0" y2="2" stroke="#4D5F6D" stroke-width="1.2"/>
        <polygon points="0,0 -4,9 0,6.5 4,9" fill="#4D5F6D"/>
        <text x="0" y="-4" text-anchor="middle" fill="#4D5F6D" font-size="8.5" font-weight="800" font-family="ui-monospace,Consolas,monospace">N</text>
      </g>

      <!-- Smooth organic saved route line -->
      <path d="{trail_d}" fill="none"
            stroke="#087975" stroke-width="3.6" stroke-linecap="round" stroke-linejoin="round"
            stroke-dasharray="{total_len}" stroke-dashoffset="{dash_offset:.1f}"/>

      <!-- Waypoint dots -->
      <g opacity="{ease_smooth((p_draw - 0.0) / 0.12):.2f}">
        <circle cx="96" cy="294" r="6" fill="#F6EFE2" stroke="#142838" stroke-width="2.5"/>
        <text x="96" y="316" text-anchor="middle" fill="#3D4E59" font-size="10.2" font-weight="700" font-family="ui-monospace,Consolas,monospace">Trailhead</text>
      </g>
      <g opacity="{ease_smooth((p_draw - 0.25) / 0.12):.2f}">
        <circle cx="222" cy="238" r="4.8" fill="#087975" stroke="#F6EFE2" stroke-width="1.8"/>
        <text x="222" y="224" text-anchor="middle" fill="#3D4E59" font-size="10" font-weight="600" font-family="ui-monospace,Consolas,monospace">Pine Fork</text>
      </g>
      <g opacity="{ease_smooth((p_draw - 0.56) / 0.12):.2f}">
        <circle cx="368" cy="248" r="4.8" fill="#087975" stroke="#F6EFE2" stroke-width="1.8"/>
        <text x="368" y="270" text-anchor="middle" fill="#3D4E59" font-size="10" font-weight="600" font-family="ui-monospace,Consolas,monospace">Timber Bridge</text>
      </g>
      <g opacity="{ease_smooth((p_draw - 0.88) / 0.12):.2f}">
        <circle cx="534" cy="198" r="9.2" fill="#087975" stroke="#F6EFE2" stroke-width="2.5"/>
        <circle cx="534" cy="198" r="3" fill="#F6EFE2"/>
        <text x="534" y="177" text-anchor="middle" fill="#0B2D2C" font-size="13" font-weight="800" font-family="Georgia,serif">North Gate</text>
        <text x="534" y="223" text-anchor="middle" fill="#087975" font-size="9.8" font-weight="700" font-family="ui-monospace,Consolas,monospace">Rev 2 &middot; saved checkpoint</text>
      </g>

      <!-- Active drawing graphite pencil riding exact curve -->
      {f'''<g transform="translate({px:.1f},{py:.1f}) rotate(-38)">
        <polygon points="0,0 11,-4.2 11,4.2" fill="#E6C9A2" stroke="#5A4632" stroke-width="0.6"/>
        <polygon points="0,0 3.8,-1.5 3.8,1.5" fill="#22282E"/>
        <rect x="11" y="-4.2" width="76" height="8.4" fill="#D5A032" stroke="#6E4E11" stroke-width="0.6"/>
        <line x1="11" y1="-1.4" x2="87" y2="-1.4" stroke="#E9C265" stroke-width="1.2" opacity="0.7"/>
        <rect x="87" y="-4.2" width="8" height="8.4" fill="#B5BDC4" stroke="#56606A" stroke-width="0.6"/>
        <rect x="95" y="-4.2" width="11" height="8.4" rx="1.5" fill="#C97F78"/>
      </g>''' if show_drawing_pencil else ''}
    </svg>

    <div class="crease"></div>

    <div class="sheet-header">
      <div>
        <div class="doc-kicker">RESTORED SNAPSHOT &bull; SYNTHETIC FIELD NOTE</div>
        <div class="doc-title">North Gate &middot; Rev 2</div>
      </div>
      <div>
        <div class="doc-rev">LOCAL UNLOCK VERIFIED</div>
        <div class="doc-date">Signed-in restore &middot; illustrated</div>
      </div>
    </div>

    <div class="slip">
      <!-- Realistic double-loop brass paperclip sitting cleanly above slip text -->
      <svg class="clip-svg" viewBox="0 0 20 38">
        <defs><linearGradient id="brass" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#8A6927"/>
          <stop offset="45%" stop-color="#DFBE6F"/>
          <stop offset="100%" stop-color="#7B5C20"/>
        </linearGradient></defs>
        <path d="M5,14 V7 A5,5 0 0 1 15,7 V28 A4,4 0 0 1 7,28 V11 A2.4,2.4 0 0 1 11.8,11 V24"
              fill="none" stroke="url(#brass)" stroke-width="2.4" stroke-linecap="round"/>
      </svg>
      <div class="slip-title">Recovery requirements</div>
      <div class="req"><span class="tick">{tick_svg if p_verify > 0.35 else ''}</span>Creator signed in</div>
      <div class="req"><span class="tick">{tick_svg if p_verify > 0.65 else ''}</span>Recovery code entered locally</div>
    </div>

    <div class="pencil-note">
      No recovery code shown.<br>Unfolds only on owner&rsquo;s device.
    </div>

    <!-- Realistic slightly distressed double-frame rubber ink stamp -->
    <div class="stamp-wrap">
      <svg viewBox="0 0 204 64" width="204" height="64">
        <defs>
          <filter id="ink" x="-5%" y="-5%" width="110%" height="110%">
            <feTurbulence type="fractalNoise" baseFrequency="0.9" numOctaves="2" seed="7" result="n"/>
            <feDisplacementMap in="SourceGraphic" in2="n" scale="1.15" xChannelSelector="R" yChannelSelector="G"/>
          </filter>
        </defs>
        <g filter="url(#ink)" fill="none" stroke="#0B6D69">
          <rect x="3" y="3" width="198" height="58" rx="6" stroke-width="3.6" opacity="0.92"/>
          <rect x="8.5" y="8.5" width="187" height="47" rx="3.5" stroke-width="1.3" opacity="0.82"/>
          <text x="102" y="40.5" text-anchor="middle" fill="#0B6D69" stroke="none"
                font-family="ui-monospace,Consolas,monospace" font-size="25" font-weight="900" letter-spacing="3.2" opacity="0.92">READ ONLY</text>
        </g>
      </svg>
    </div>

    <div class="margin-footer">
      <span>OMITTED: private contacts &bull; notes &bull; manual coords &bull; peer history</span>
      <span>NO EDIT OR SIGNING RIGHTS</span>
    </div>
  </div>

  <!-- Tactile cedar graphite pencil resting quietly beside the sheet -->
  <svg class="resting-pencil" viewBox="0 0 30 212" width="30" height="212">
    <!-- Pink eraser -->
    <rect x="8" y="4" width="14" height="14" rx="3" fill="#C97F78" stroke="#7A423C" stroke-width="0.7"/>
    <!-- Brass ferrule with crimp rings -->
    <rect x="8" y="16" width="14" height="16" fill="#C6CFD6" stroke="#535D66" stroke-width="0.7"/>
    <line x1="8" y1="20" x2="22" y2="20" stroke="#6E7882" stroke-width="1"/>
    <line x1="8" y1="24" x2="22" y2="24" stroke="#6E7882" stroke-width="1"/>
    <line x1="8" y1="28" x2="22" y2="28" stroke="#6E7882" stroke-width="1"/>
    <!-- Hex yellow cedar barrel (3 lit facets) -->
    <rect x="8" y="32" width="4.5" height="146" fill="#B58220"/>
    <rect x="12.5" y="32" width="5" height="146" fill="#E3B34C"/>
    <rect x="17.5" y="32" width="4.5" height="146" fill="#CE992F"/>
    <!-- Sharpened wood cone & graphite core -->
    <polygon points="8,178 22,178 15,208" fill="#E4C69E" stroke="#6E5233" stroke-width="0.6"/>
    <polygon points="12.4,196 17.6,196 15,208" fill="#23292F"/>
  </svg>
</div>
</body></html>"""


SCENES = {
    "instrument": (800, 360, instrument_html, 8.6, 6.5, "cold-phones"),
    "blueprint": (800, 480, blueprint_html, 11.5, 6.5, "backup-scope"),
    "fieldnote": (800, 440, fieldnote_html, 9.1, 7.5, "read-only-restore"),
}


def build_timeline(scene_name: str) -> list[tuple[float, int]]:
    """Deterministic (timestamp_s, duration_ms) schedule with calm >=1.5s holds."""
    if scene_name == "instrument":
        tl: list[tuple[float, int]] = []
        # 0.00–0.96s gentle damped needle settle (13 frames @ 80ms) + 1.70s hold
        for i in range(13):
            tl.append((round(i * 0.08, 3), 80))
        tl.append((1.10, 1600))
        # 2.70–3.42s OLED scores reveal + 1.55s hold
        for i in range(10):
            tl.append((round(2.70 + i * 0.08, 3), 80))
        tl.append((3.50, 1550))
        # 5.05–5.65s advisory lamp lights + 2.95s hold
        for i in range(8):
            tl.append((round(5.05 + i * 0.08, 3), 80))
        tl.append((6.50, 2950))
        return tl

    if scene_name == "blueprint":
        tl = []
        # Clear opening frame briefly -> 0.25–1.05s opt-in + Cognito JWT + 1.55s hold
        tl.append((0.0, 250))
        for i in range(11):
            tl.append((round(0.25 + i * 0.08, 3), 80))
        tl.append((1.20, 1550))
        # 2.60–3.96s API Gateway arm opens + 3 Lambda checks + 1.50s hold
        for i in range(18):
            tl.append((round(2.60 + i * 0.08, 3), 80))
        tl.append((4.10, 1500))
        # 5.25–5.97s DynamoDB atomic commit + 1.70s hold
        for i in range(10):
            tl.append((round(5.25 + i * 0.08, 3), 80))
        tl.append((6.50, 1700))
        # 7.65–8.93s time-cut deletion branch wakes & clears row + 2.60s hold
        for i in range(17):
            tl.append((round(7.65 + i * 0.08, 3), 80))
        tl.append((9.40, 2600))
        return tl

    if scene_name == "fieldnote":
        tl = []
        # 0.0–1.8s clear folded opening sheet + requirements slip
        tl.append((0.0, 1800))
        # 1.85–3.21s verification ticks + unfold crease
        for i in range(18):
            tl.append((round(1.85 + i * 0.08, 3), 80))
        # 3.28–5.12s smooth cedar pencil traces cubic-Bezier route
        for i in range(24):
            tl.append((round(3.28 + i * 0.08, 3), 80))
        # 5.18–5.50s pencil glides to desk margin
        for i in range(5):
            tl.append((round(5.18 + i * 0.08, 3), 80))
        # 5.60–6.08s READ ONLY rubber ink stamp presses + 3.0s hold
        for i in range(7):
            tl.append((round(5.60 + i * 0.08, 3), 80))
        tl.append((7.50, 3000))
        return tl

    raise ValueError(f"Unknown scene: {scene_name}")


def quantize_with_shared_palette(frames: list[Image.Image], dither: Image.Dither) -> list[Image.Image]:
    """Build one stable 256-color adaptive palette from key frames to prevent flicker."""
    n = len(frames)
    sample_idx = sorted({0, n // 4, n // 2, (3 * n) // 4, n - 1})
    w, h = frames[0].size
    strip = Image.new("RGB", (w, h * len(sample_idx)))
    for k, idx in enumerate(sample_idx):
        strip.paste(frames[idx], (0, k * h))
    master_p = strip.quantize(colors=256, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE)
    return [fr.quantize(palette=master_p, dither=dither) for fr in frames]


def export_animations(only: list[str] | None = None) -> None:
    """Export GIFs and static WebP posters sequentially (low-RAM friendly)."""
    MEDIA_DIR.mkdir(parents=True, exist_ok=True)
    targets = only or list(SCENES.keys())
    with sync_playwright() as p:
        browser = p.chromium.launch()
        for name in targets:
            w, h, fn, _dur, poster_t, out_stem = SCENES[name]
            timeline = build_timeline(name)
            page = browser.new_page(viewport={"width": w, "height": h}, device_scale_factor=1)
            rgb_frames: list[Image.Image] = []
            durations: list[int] = []
            for t_s, dur_ms in timeline:
                page.set_content(fn(t_s))
                page.wait_for_timeout(45)
                raw = page.screenshot(type="png")
                rgb_frames.append(Image.open(io.BytesIO(raw)).convert("RGB"))
                durations.append(dur_ms)

            # Export crisp static WebP poster at exact poster_t
            page.set_content(fn(poster_t))
            page.wait_for_timeout(60)
            poster_raw = page.screenshot(type="png")
            poster_img = Image.open(io.BytesIO(poster_raw)).convert("RGB")
            poster_path = MEDIA_DIR / f"{out_stem}-still.webp"
            poster_img.save(poster_path, format="WEBP", quality=90, method=6)
            page.close()

            # Use gentle dithering on textured paper/gradients; clean quantization on sharp diagram
            dither_mode = Image.Dither.NONE if name == "blueprint" else Image.Dither.FLOYDSTEINBERG
            pal_frames = quantize_with_shared_palette(rgb_frames, dither=dither_mode)
            gif_path = MEDIA_DIR / f"{out_stem}.gif"
            pal_frames[0].save(
                gif_path,
                format="GIF",
                save_all=True,
                append_images=pal_frames[1:],
                duration=durations,
                loop=0,
                optimize=True,
                disposal=1,
            )
            total_s = sum(durations) / 1000.0
            print(
                f"EXPORTED {name} -> {gif_path.name} ({gif_path.stat().st_size:,} B, "
                f"{len(pal_frames)} frames, {total_s:.2f}s) | "
                f"{poster_path.name} ({poster_path.stat().st_size:,} B)"
            )
            # Release frame buffers before starting next scene on 8 GB RAM host
            del rgb_frames, pal_frames
        browser.close()


def build_contact_sheet_and_mobile(review_dir: pathlib.Path) -> None:
    review_dir.mkdir(parents=True, exist_ok=True)
    ng = Image.open(MEDIA_DIR / "north-gate.gif")
    ng.seek(min(ng.n_frames - 1, 70))
    ng_frame = ng.convert("RGB").resize((800, 450), Image.Resampling.LANCZOS)

    c1 = Image.open(review_dir / "instrument_kf.png").convert("RGB")
    c2 = Image.open(review_dir / "blueprint_kf.png").convert("RGB")
    c3 = Image.open(review_dir / "fieldnote_kf.png").convert("RGB")

    # 1. Desktop 4-keyframe contact sheet (2x2) + evenly spaced blind thumbnail strip
    sheet_w, sheet_h = 1680, 1296
    sheet = Image.new("RGB", (sheet_w, sheet_h), "#F2F5F8")
    draw = ImageDraw.Draw(sheet)
    try:
        title_f = ImageFont.truetype("segoeuib.ttf", 22)
        sub_f = ImageFont.truetype("segoeui.ttf", 14)
        cap_f = ImageFont.truetype("segoeuib.ttf", 15)
    except OSError:
        title_f = sub_f = cap_f = ImageFont.load_default()

    draw.text((28, 22), "LASTPULSE Visual Redesign — Design Review Contact Sheet (4 Unique Chapters)", fill="#10283D", font=title_f)
    draw.text((28, 52), "Check: phones (existing) · anodized weather gauge · pale-blue AWS cutaway · cream folded topographic field note", fill="#426078", font=sub_f)

    placements = [
        ("Hero (Unchanged): north-gate.gif · 800×450 (16:9)", ng_frame, 28, 94),
        ("Ch 1: Winter Instrument Display · 800×360 (replaces cold-phones)", c1, 852, 94),
        ("Ch 2: AWS Architecture Cutaway · 800×480 (replaces backup-scope)", c2, 28, 594),
        ("Ch 3: Restored Field Note · 800×440 (replaces read-only-restore)", c3, 852, 594),
    ]
    for label_txt, img, x, y in placements:
        draw.text((x, y - 22), label_txt, fill="#1B3A57", font=cap_f)
        sheet.paste(img, (x, y))

    # Evenly centered blind silhouette strip (NO titles — instant silhouette recognition check!)
    draw.rectangle((28, 1106, sheet_w - 28, 1272), fill="#FFFFFF", outline="#CBD5E1", width=2)
    draw.text((52, 1116), "Thumbnail silhouette check (titles intentionally omitted):", fill="#475569", font=sub_f)
    slot_w, slot_h, gap = 280, 116, 108
    start_x = (sheet_w - (4 * slot_w + 3 * gap)) // 2
    for idx, thumb_img in enumerate((ng_frame, c1, c2, c3)):
        ratio = min(slot_w / thumb_img.width, slot_h / thumb_img.height)
        tw, th = round(thumb_img.width * ratio), round(thumb_img.height * ratio)
        bx = start_x + idx * (slot_w + gap)
        sheet.paste(thumb_img.resize((tw, th), Image.Resampling.LANCZOS), (bx + (slot_w - tw) // 2, 1144 + (slot_h - th) // 2))

    sheet.save(review_dir / "contact_sheet_4_chapters.png")

    # 2. 375px Mobile vertical preview (stacked as on GitHub mobile)
    mw, col_w, pad = 375, 343, 16
    sections = [
        ("LASTPULSE", "North Gate (existing hero)", ng_frame),
        ("Which phone should stay active?", "Ch 1 · Winter instrument display", c1),
        ("Inside an encrypted backup", "Ch 2 · AWS engineering cutaway", c2),
        ("What comes back after a phone is lost?", "Ch 3 · Restored field note", c3),
    ]
    total_h = 24
    scaled_imgs = []
    for htxt, stxt, im in sections:
        sh = round(im.height * (col_w / im.width))
        scaled_imgs.append((htxt, stxt, im.resize((col_w, sh), Image.Resampling.LANCZOS)))
        total_h += 54 + sh + 24
    mob = Image.new("RGB", (mw, total_h), "#FFFFFF")
    mdraw = ImageDraw.Draw(mob)
    yy = 18
    for htxt, stxt, sim in scaled_imgs:
        mdraw.text((pad, yy), htxt, fill="#10283D", font=cap_f)
        mdraw.text((pad, yy + 22), stxt, fill="#64748B", font=sub_f)
        mob.paste(sim, (pad, yy + 44))
        yy += 44 + sim.height + 24
    mob.save(review_dir / "mobile_375_preview.png")


def render_keyframes(review_dir: pathlib.Path) -> None:
    review_dir.mkdir(parents=True, exist_ok=True)
    with sync_playwright() as p:
        browser = p.chromium.launch()
        for name, (w, h, fn, _dur, kf_t, _out) in SCENES.items():
            page = browser.new_page(viewport={"width": w, "height": h}, device_scale_factor=1)
            page.set_content(fn(kf_t))
            page.wait_for_timeout(120)
            out_png = review_dir / f"{name}_kf.png"
            page.screenshot(path=str(out_png))
            print(f"WROTE keyframe {out_png} ({w}x{h} at t={kf_t}s)")
            page.close()
        browser.close()
    build_contact_sheet_and_mobile(review_dir)
    print(f"WROTE contact sheet & mobile preview in {review_dir}")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--keyframes", action="store_true", help="Render static design-review keyframes + contact sheet")
    parser.add_argument("--animate", action="store_true", help="Export full GIF animations + WebP posters sequentially")
    parser.add_argument("--scene", choices=list(SCENES.keys()), help="Limit --animate to a single scene")
    parser.add_argument("--review-dir", type=pathlib.Path, default=DEFAULT_REVIEW_DIR)
    args = parser.parse_args()
    if args.animate:
        export_animations([args.scene] if args.scene else None)
    else:
        render_keyframes(args.review_dir)


if __name__ == "__main__":
    main()
