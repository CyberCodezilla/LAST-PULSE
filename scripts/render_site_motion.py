"""Render 4 distinct, truly transparent RGBA motion assets (GIF + animated WebP + static WebP poster) for LASTPULSE by FrostRelay.

Reproducible, self-contained Pillow renderer using 2x supersampling for silky anti-aliased edges on dark, light, and checkerboard surfaces.
"""
import math
import pathlib
from PIL import Image, ImageDraw, ImageFont

OUT = pathlib.Path(r"C:\Users\Win10\Desktop\Last-Pulse-launch\web\public\motion")
OUT.mkdir(parents=True, exist_ok=True)
CHK = pathlib.Path(r"C:\Users\Win10\Desktop\lastpulse-launch-state\motion_qa")
CHK.mkdir(parents=True, exist_ok=True)

def load_font(size: int, bold: bool = False):
    candidates = [
        r"C:\Windows\Fonts\segoeuib.ttf" if bold else r"C:\Windows\Fonts\segoeui.ttf",
        r"C:\Windows\Fonts\arialbd.ttf" if bold else r"C:\Windows\Fonts\arial.ttf",
    ]
    for p in candidates:
        if pathlib.Path(p).exists():
            return ImageFont.truetype(p, size)
    return ImageFont.load_default()

def ease_out_cubic(x: float) -> float:
    x = max(0.0, min(1.0, x))
    return 1.0 - (1.0 - x) ** 3

def ease_in_out(x: float) -> float:
    x = max(0.0, min(1.0, x))
    return x * x * (3.0 - 2.0 * x)

def ease_out_back(x: float) -> float:
    x = max(0.0, min(1.0, x))
    c1, c3 = 1.70158, 2.70158
    return 1.0 + c3 * (x - 1.0) ** 3 + c1 * (x - 1.0) ** 2

def lerp(a, b, t):
    return a + (b - a) * t

def save_triplet(name: str, frames_rgba: list[Image.Image], dur_ms: int):
    # Static final meaningful still (WebP with alpha)
    still = frames_rgba[-1]
    still_path = OUT / f"{name}-still.webp"
    still.save(still_path, "WEBP", lossless=False, quality=90, method=6)

    # Animated WebP with smooth alpha (loop=0? Wait: play once -> loop=1 in WebP means 1 iteration; we also support Replay by reloading src!)
    webp_path = OUT / f"{name}.webp"
    frames_rgba[0].save(
        webp_path,
        "WEBP",
        save_all=True,
        append_images=frames_rgba[1:],
        duration=dur_ms,
        loop=0,
        lossless=False,
        quality=84,
        method=4,
    )

    # Portable transparent GIF (crisp binary alpha against transparent slot 255)
    gif_frames = []
    for im in frames_rgba:
        alpha = im.split()[3]
        rgb = im.convert("RGB")
        # Quantize RGB to 255 colors leaving index 255 reserved for transparency
        q = rgb.quantize(colors=255, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE)
        mask = Image.eval(alpha, lambda a: 255 if a < 96 else 0)
        q.paste(255, mask)
        gif_frames.append(q)
    gif_path = OUT / f"{name}.gif"
    gif_frames[0].save(
        gif_path,
        "GIF",
        save_all=True,
        append_images=gif_frames[1:],
        duration=dur_ms,
        loop=0,
        transparency=255,
        disposal=2,
        optimize=True,
    )
    # Build dark/light/checkerboard QA strip of final frame
    w, h = still.size
    qa = Image.new("RGBA", (w * 3, h), (255, 255, 255, 255))
    # Dark navy
    d_bg = Image.new("RGBA", (w, h), (8, 18, 30, 255))
    d_bg.alpha_composite(still)
    qa.paste(d_bg, (0, 0))
    # Light snowfield
    l_bg = Image.new("RGBA", (w, h), (226, 238, 248, 255))
    l_bg.alpha_composite(still)
    qa.paste(l_bg, (w, 0))
    # Checkerboard
    cb = Image.new("RGBA", (w, h), (204, 204, 204, 255))
    cd = ImageDraw.Draw(cb)
    sq = 24
    for y in range(0, h, sq):
        for x in range(0, w, sq):
            if ((x // sq) + (y // sq)) % 2 == 0:
                cd.rectangle((x, y, x + sq, y + sq), fill=(242, 242, 242, 255))
    cb.alpha_composite(still)
    qa.paste(cb, (w * 2, 0))
    qa.convert("RGB").save(CHK / f"{name}_qa.png")

    print(f"OK {name}: gif={gif_path.stat().st_size:,}B webp={webp_path.stat().st_size:,}B still={still_path.stat().st_size:,}B ({len(frames_rgba)} frames)")


def draw_receipt_frame(t: float) -> Image.Image:
    """Orange route line draws A->B, folds into a signed slip, returns with verified green tick (rev 2)."""
    S = 2
    W, H = 640 * S, 260 * S
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im, "RGBA")
    fb = load_font(20 * S, True)
    fs = load_font(14 * S, False)
    fm = load_font(16 * S, True)

    ax, ay = 108 * S, 130 * S
    bx, by = 532 * S, 130 * S

    # Two minimal aluminum device tokens (A & B)
    for cx, label, sub, stroke in [
        (ax, "Phone A", "Creator", (255, 118, 46, 255)),
        (bx, "Phone B", "Companion", (125, 211, 252, 255)),
    ]:
        d.rounded_rectangle((cx - 64 * S, ay - 76 * S, cx + 64 * S, ay + 76 * S), radius=20 * S,
                            fill=(12, 25, 42, 255), outline=(64, 92, 122, 255), width=2 * S)
        d.rounded_rectangle((cx - 54 * S, ay - 62 * S, cx + 54 * S, ay + 54 * S), radius=12 * S,
                            fill=(17, 36, 58, 255), outline=stroke, width=2 * S)
        tb = d.textbbox((0, 0), label, font=fb)
        d.text((cx - (tb[2] - tb[0]) / 2, ay - 28 * S), label, font=fb, fill=(224, 242, 254, 255))
        tb2 = d.textbbox((0, 0), sub, font=fs)
        d.text((cx - (tb2[2] - tb2[0]) / 2, ay + 2 * S), sub, font=fs, fill=(148, 163, 184, 255))
        # Revision pill inside device
        if cx == ax:
            pill_txt = "rev 2 · VERIFIED" if t >= 0.80 else "rev 2 · LOCAL"
            pill_col = (34, 197, 94, 255) if t >= 0.80 else (255, 118, 46, 255)
        else:
            pill_txt = "rev 2 · SAVED" if t >= 0.48 else "rev 1 · OLD"
            pill_col = (34, 197, 94, 255) if t >= 0.48 else (148, 163, 184, 255)
        tp = d.textbbox((0, 0), pill_txt, font=load_font(10 * S, True))
        pw = tp[2] - tp[0] + 16 * S
        d.rounded_rectangle((cx - pw / 2, ay + 26 * S, cx + pw / 2, ay + 46 * S), radius=10 * S,
                            fill=(8, 18, 30, 255), outline=pill_col, width=int(1.5 * S))
        d.text((cx - (tp[2] - tp[0]) / 2, ay + 29 * S - tp[1]), pill_txt, font=load_font(10 * S, True), fill=pill_col)

    # Track curve (orange forward A -> B, upper arc)
    pts_fwd = []
    segs = 48
    for i in range(segs + 1):
        u = i / segs
        x = lerp(ax + 66 * S, bx - 66 * S, u)
        y = ay - 28 * S - math.sin(u * math.pi) * 34 * S
        pts_fwd.append((x, y))
    # Track curve (verified green return B -> A, lower arc)
    pts_ret = []
    for i in range(segs + 1):
        u = i / segs
        x = lerp(bx - 66 * S, ax + 66 * S, u)
        y = ay + 28 * S + math.sin(u * math.pi) * 34 * S
        pts_ret.append((x, y))

    # Faint rails
    d.line(pts_fwd, fill=(255, 118, 46, 55), width=2 * S)
    d.line(pts_ret, fill=(34, 197, 94, 50), width=2 * S)

    # Animated orange route line (0.04 -> 0.42)
    p_fwd = ease_in_out((t - 0.04) / 0.36)
    if p_fwd > 0.01:
        k = max(2, int(p_fwd * segs) + 1)
        d.line(pts_fwd[:k], fill=(255, 118, 46, 255), width=5 * S, joint="curve")
        hx, hy = pts_fwd[min(k - 1, segs)]
        d.ellipse((hx - 8 * S, hy - 8 * S, hx + 8 * S, hy + 8 * S), fill=(255, 118, 46, 255), outline=(255, 240, 224, 255), width=2 * S)

    # Route slip card at top center
    if t >= 0.16:
        sc = ease_out_back(min(1.0, (t - 0.16) / 0.16))
        cw, ch = 152 * S * min(1.05, sc), 40 * S
        cx0, cy0 = 320 * S - cw / 2, 22 * S
        d.rounded_rectangle((cx0, cy0, cx0 + cw, cy0 + ch), radius=12 * S,
                            fill=(16, 32, 51, 255), outline=(255, 118, 46, 255), width=2 * S)
        lbl = "North Gate · rev 2"
        tl = d.textbbox((0, 0), lbl, font=fm)
        d.text((320 * S - (tl[2] - tl[0]) / 2, cy0 + (ch - (tl[3] - tl[1])) / 2 - tl[1]), lbl, font=fm, fill=(224, 242, 254, 255))

    # Animated green signed receipt returning (0.50 -> 0.84)
    p_ret = ease_in_out((t - 0.50) / 0.34)
    if p_ret > 0.01:
        k = max(2, int(p_ret * segs) + 1)
        d.line(pts_ret[:k], fill=(34, 197, 94, 255), width=5 * S, joint="curve")
        rx, ry = pts_ret[min(k - 1, segs)]
        # Folded slip traveling along lower arc
        rw, rh = 34 * S, 24 * S
        d.rounded_rectangle((rx - rw / 2, ry - rh / 2, rx + rw / 2, ry + rh / 2), radius=5 * S,
                            fill=(11, 34, 26, 255), outline=(34, 197, 94, 255), width=2 * S)
        d.line([(rx - 8 * S, ry), (rx - 2 * S, ry + 5 * S), (rx + 9 * S, ry - 6 * S)], fill=(34, 197, 94, 255), width=3 * S)

    # Signed stamp bottom center once returned
    if t >= 0.78:
        al = int(255 * ease_out_cubic((t - 0.78) / 0.14))
        sw, sh = 204 * S, 40 * S
        sx0, sy0 = 320 * S - sw / 2, 198 * S
        d.rounded_rectangle((sx0, sy0, sx0 + sw, sy0 + sh), radius=20 * S,
                            fill=(10, 35, 25, al), outline=(34, 197, 94, al), width=2 * S)
        lbl = "ECDSA Receipt · rev 2"
        tl = d.textbbox((0, 0), lbl, font=fm)
        d.text((320 * S - (tl[2] - tl[0]) / 2, sy0 + (sh - (tl[3] - tl[1])) / 2 - tl[1]), lbl, font=fm, fill=(134, 239, 172, al))

    return im.resize((640, 260), Image.Resampling.LANCZOS)


def draw_cold_dial_frame(t: float) -> Image.Image:
    """Calibrated mechanical dual-needle thermometer/CSI dial: A=3°C (34%, CSI 60), B=18°C (48%, CSI 0)."""
    S = 2
    W, H = 560 * S, 360 * S
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im, "RGBA")
    cx, cy, R = 280 * S, 192 * S, 134 * S

    # Outer brushed aluminum bezel ring (standalone mechanical instrument)
    d.ellipse((cx - R - 16 * S, cy - R - 16 * S, cx + R + 16 * S, cy + R + 16 * S),
              fill=(24, 38, 56, 255), outline=(100, 128, 158, 255), width=4 * S)
    d.ellipse((cx - R - 4 * S, cy - R - 4 * S, cx + R + 4 * S, cy + R + 4 * S),
              fill=(9, 20, 34, 255), outline=(45, 70, 96, 255), width=2 * S)

    # Temperature arc scale (-10°C -> 30°C mapped to 135° -> 405°)
    def deg_for_temp(temp_c: float) -> float:
        return 135.0 + (temp_c - (-10.0)) / 40.0 * 270.0

    # Cold danger zone arc (-10..5°C) & nominal arc (5..30°C)
    d.arc((cx - R + 14 * S, cy - R + 14 * S, cx + R - 14 * S, cy + R - 14 * S), 135, deg_for_temp(5), fill=(255, 118, 46, 200), width=8 * S)
    d.arc((cx - R + 14 * S, cy - R + 14 * S, cx + R - 14 * S, cy + R - 14 * S), deg_for_temp(5), 405, fill=(125, 211, 252, 160), width=8 * S)

    f_tick = load_font(12 * S, True)
    for tc in range(-10, 31, 2):
        ang = math.radians(deg_for_temp(tc))
        major = (tc % 10 == 0)
        r_out = R - 20 * S
        r_in = R - (34 * S if major else 26 * S)
        d.line([(cx + math.cos(ang) * r_in, cy + math.sin(ang) * r_in),
                (cx + math.cos(ang) * r_out, cy + math.sin(ang) * r_out)],
               fill=(224, 242, 254, 240 if major else 120), width=(3 if major else 1) * S)
        if major:
            rt = R - 50 * S
            txt = f"{tc}°"
            tb = d.textbbox((0, 0), txt, font=f_tick)
            d.text((cx + math.cos(ang) * rt - (tb[2] - tb[0]) / 2,
                    cy + math.sin(ang) * rt - (tb[3] - tb[1]) / 2),
                   txt, font=f_tick, fill=(186, 230, 253, 255))

    # Animate both mechanical needles with subtle damped spring feel
    p_a = ease_out_back(min(1.0, max(0.0, (t - 0.08) / 0.50)))
    p_b = ease_out_back(min(1.0, max(0.0, (t - 0.16) / 0.50)))
    ta = lerp(22.0, 3.0, p_a)
    tb_temp = lerp(22.0, 18.0, p_b)

    def draw_needle(temp_c, color, length):
        ang = math.radians(deg_for_temp(temp_c))
        tx = cx + math.cos(ang) * length
        ty = cy + math.sin(ang) * length
        lx = cx + math.cos(ang + math.pi / 2) * 5 * S
        ly = cy + math.sin(ang + math.pi / 2) * 5 * S
        rx = cx + math.cos(ang - math.pi / 2) * 5 * S
        ry = cy + math.sin(ang - math.pi / 2) * 5 * S
        d.polygon([(tx, ty), (lx, ly), (rx, ry)], fill=color)

    draw_needle(ta, (255, 118, 46, 255), R - 34 * S)
    draw_needle(tb_temp, (125, 211, 252, 255), R - 46 * S)
    # Center spindle cap
    d.ellipse((cx - 12 * S, cy - 12 * S, cx + 12 * S, cy + 12 * S), fill=(224, 242, 254, 255), outline=(15, 28, 44, 255), width=3 * S)

    # Dial title
    ft = load_font(12 * S, True)
    tt = d.textbbox((0, 0), "BATTERY °C", font=ft)
    d.text((cx - (tt[2] - tt[0]) / 2, cy - 60 * S), "BATTERY °C", font=ft, fill=(148, 163, 184, 255))

    # Side callout tags once needles start settling
    f_lbl = load_font(14 * S, True)
    f_sm = load_font(11 * S, False)
    # A (left bottom)
    d.rounded_rectangle((10 * S, 246 * S, 184 * S, 316 * S), radius=14 * S, fill=(16, 28, 44, 255), outline=(255, 118, 46, 255), width=2 * S)
    d.text((24 * S, 258 * S), "Phone A · 3 °C", font=f_lbl, fill=(255, 166, 112, 255))
    d.text((24 * S, 283 * S), "34% · CSI 60 / 100", font=f_sm, fill=(224, 242, 254, 255))
    # B (right bottom)
    d.rounded_rectangle((376 * S, 246 * S, 550 * S, 316 * S), radius=14 * S, fill=(16, 28, 44, 255), outline=(125, 211, 252, 255), width=2 * S)
    d.text((390 * S, 258 * S), "Phone B · 18 °C", font=f_lbl, fill=(125, 211, 252, 255))
    d.text((390 * S, 283 * S), "48% · CSI 0 / 100", font=f_sm, fill=(224, 242, 254, 255))

    # Recommendation pill fades in ONLY after readings settle (t >= 0.72)
    if t >= 0.72:
        al = int(255 * ease_out_cubic((t - 0.72) / 0.16))
        msg = "Advisory: B · Group decides"
        tm = d.textbbox((0, 0), msg, font=f_lbl)
        mw = (tm[2] - tm[0]) + 32 * S
        d.rounded_rectangle((cx - mw / 2, 312 * S, cx + mw / 2, 348 * S), radius=18 * S,
                            fill=(12, 38, 30, al), outline=(34, 197, 94, al), width=2 * S)
        d.text((cx - (tm[2] - tm[0]) / 2, 319 * S), msg, font=f_lbl, fill=(134, 239, 172, al))

    return im.resize((560, 360), Image.Resampling.LANCZOS)


def draw_cloud_cutaway_frame(t: float) -> Image.Image:
    """Isometric 4-layer AWS cutaway: Cognito -> API Gateway -> Lambda -> DynamoDB rising into alignment & lighting up."""
    S = 2
    W, H = 560 * S, 360 * S
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im, "RGBA")
    cx = 224 * S

    layers = [
        ("DynamoDB", "Ciphertext only", (34, 197, 94), 278, 0.70),
        ("Lambda", "Verifies proof & seq", (125, 211, 252), 212, 0.52),
        ("API Gateway", "Checks token & route", (125, 211, 252), 146, 0.34),
        ("Cognito PKCE", "Identity token only", (255, 118, 46), 80, 0.16),
    ]
    rise = ease_out_cubic(min(1.0, t / 0.32))
    fl = load_font(16 * S, True)
    fs = load_font(12 * S, False)

    for idx, (title, desc, rgb, base_y, lit_at) in enumerate(layers):
        # Layers start separated and rise gently into neat stack
        spread = (3 - idx) * 18 * S * (1.0 - rise)
        yc = int(base_y * S + spread - 12 * S * (1.0 - rise))
        lit = max(0.0, min(1.0, (t - lit_at) / 0.16))
        pw, ph = 152 * S, 32 * S

        # Diamond slab polygon
        top_poly = [(cx, yc - ph), (cx + pw, yc), (cx, yc + ph), (cx - pw, yc)]
        left_side = [(cx - pw, yc), (cx, yc + ph), (cx, yc + ph + 14 * S), (cx - pw, yc + 14 * S)]
        right_side = [(cx + pw, yc), (cx, yc + ph), (cx, yc + ph + 14 * S), (cx + pw, yc + 14 * S)]

        fill_top = (int(lerp(16, rgb[0] * 0.35 + 16, lit)),
                    int(lerp(32, rgb[1] * 0.35 + 24, lit)),
                    int(lerp(51, rgb[2] * 0.35 + 32, lit)), 255)
        edge = (*rgb, int(lerp(115, 255, lit)))

        d.polygon(left_side, fill=(10, 20, 34, 255), outline=edge)
        d.polygon(right_side, fill=(14, 28, 46, 255), outline=edge)
        d.polygon(top_poly, fill=fill_top, outline=edge)
        d.line(top_poly + [top_poly[0]], fill=edge, width=2 * S)

        # Connector dot + dark backing pill so labels stay razor-sharp on navy, snow, AND checkerboard!
        dot_x = cx + pw + 16 * S
        d.line([(cx + pw - 2 * S, yc), (dot_x, yc)], fill=edge, width=2 * S)
        d.ellipse((dot_x - 5 * S, yc - 5 * S, dot_x + 5 * S, yc + 5 * S), fill=(*rgb, int(lerp(110, 255, lit))))
        chip_x0 = dot_x + 12 * S
        chip_x1 = 552 * S
        d.rounded_rectangle((chip_x0, yc - 25 * S, chip_x1, yc + 25 * S), radius=11 * S,
                            fill=(11, 23, 39, 255), outline=edge, width=int(1.5 * S))
        d.text((chip_x0 + 14 * S, yc - 18 * S), title, font=fl, fill=(224, 242, 254, 255))
        d.text((chip_x0 + 14 * S, yc + 3 * S), desc, font=fs, fill=(168, 190, 212, 255))

    # Downward packet pulse descending through aligned layers
    if t >= 0.28:
        u = min(1.0, (t - 0.28) / 0.56)
        py = lerp(80 * S, 278 * S, ease_in_out(u))
        d.ellipse((cx - 10 * S, py - 10 * S, cx + 10 * S, py + 10 * S), fill=(255, 118, 46, 255), outline=(255, 248, 235, 255), width=2 * S)

    return im.resize((560, 360), Image.Resampling.LANCZOS)


def draw_route_fold_frame(t: float) -> Image.Image:
    """Cream field route sheet unfolds, orange trail ink draws to North Gate, READ-ONLY stamp lands."""
    S = 2
    W, H = 560 * S, 360 * S
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im, "RGBA")

    unfold = ease_out_cubic(min(1.0, t / 0.34))
    panel_w = int(152 * S)
    mid_x = W // 2
    top_y, bot_y = 46 * S, 314 * S

    # Center fixed sheet panel
    d.rounded_rectangle((mid_x - panel_w // 2, top_y, mid_x + panel_w // 2, bot_y), radius=6 * S,
                        fill=(244, 239, 226, 255), outline=(203, 194, 174, 255), width=2 * S)
    # Left & right unfolding panels (foreshortened width!)
    lw = int(panel_w * unfold)
    if lw > 6 * S:
        # Left panel (slightly shaded during fold)
        shade = int(lerp(215, 238, unfold))
        d.rectangle((mid_x - panel_w // 2 - lw, top_y + int((1 - unfold) * 14 * S),
                     mid_x - panel_w // 2, bot_y - int((1 - unfold) * 14 * S)),
                    fill=(shade, shade - 5, shade - 18, 255), outline=(196, 186, 166, 255), width=2 * S)
        # Right panel
        d.rectangle((mid_x + panel_w // 2, top_y + int((1 - unfold) * 14 * S),
                     mid_x + panel_w // 2 + lw, bot_y - int((1 - unfold) * 14 * S)),
                    fill=(shade + 2, shade - 3, shade - 16, 255), outline=(196, 186, 166, 255), width=2 * S)

    # Subtle topographic lines on unfolded sheet
    if unfold > 0.65:
        al = int(255 * (unfold - 0.65) / 0.35)
        for dy in [88, 128, 168, 212, 256]:
            d.line([(mid_x - 208 * S, dy * S), (mid_x + 208 * S, (dy - 12) * S)], fill=(180, 172, 152, int(al * 0.45)), width=1 * S)
        # Header title
        d.text((mid_x - 202 * S, 64 * S), "RESTORED ROUTE SHEET", font=load_font(12 * S, True), fill=(30, 41, 59, al))

    # Orange route ink draws across sheet (0.34 -> 0.72)
    route_pts = [(112 * S, 244 * S), (190 * S, 206 * S), (266 * S, 218 * S), (350 * S, 156 * S), (424 * S, 128 * S)]
    p_ink = ease_in_out((t - 0.34) / 0.36)
    if p_ink > 0.01:
        # Interpolate polyline
        n_seg = len(route_pts) - 1
        pos = p_ink * n_seg
        drawn = [route_pts[0]]
        for i in range(n_seg):
            if pos >= i + 1:
                drawn.append(route_pts[i + 1])
            elif pos > i:
                u = pos - i
                drawn.append((lerp(route_pts[i][0], route_pts[i + 1][0], u), lerp(route_pts[i][1], route_pts[i + 1][1], u)))
        if len(drawn) >= 2:
            d.line(drawn, fill=(234, 88, 12, 255), width=6 * S, joint="curve")
        for idx, (px, py) in enumerate(route_pts):
            if pos >= idx - 0.05:
                d.ellipse((px - 7 * S, py - 7 * S, px + 7 * S, py + 7 * S), fill=(255, 118, 46, 255), outline=(244, 239, 226, 255), width=2 * S)
        if p_ink > 0.85:
            d.text((346 * S, 96 * S), "North Gate", font=load_font(17 * S, True), fill=(15, 23, 42, 255))

    # Crisp READ-ONLY ink stamp lands at t >= 0.74
    if t >= 0.74:
        st_p = ease_out_back(min(1.0, (t - 0.74) / 0.16))
        al = int(255 * min(1.0, (t - 0.74) / 0.12))
        stamp = Image.new("RGBA", (220 * S, 70 * S), (0, 0, 0, 0))
        sd = ImageDraw.Draw(stamp, "RGBA")
        sd.rounded_rectangle((6 * S, 6 * S, 214 * S, 64 * S), radius=10 * S,
                             fill=(244, 239, 226, 210), outline=(14, 116, 144, al), width=5 * S)
        f_st = load_font(22 * S, True)
        ts = sd.textbbox((0, 0), "READ-ONLY", font=f_st)
        sd.text((110 * S - (ts[2] - ts[0]) / 2, 35 * S - (ts[3] - ts[1]) / 2 - ts[1]),
                "READ-ONLY", font=f_st, fill=(14, 116, 144, al))
        rot = stamp.rotate(10, resample=Image.Resampling.BICUBIC, expand=True)
        sc = lerp(1.22, 1.0, min(1.0, st_p))
        rw, rh = int(rot.width * sc), int(rot.height * sc)
        rot = rot.resize((rw, rh), Image.Resampling.LANCZOS)
        im.alpha_composite(rot, (238 * S - rw // 2, 240 * S - rh // 2))

    return im.resize((560, 360), Image.Resampling.LANCZOS)


def main():
    # (name, draw_fn, num_frames, frame_ms)
    jobs = [
        ("receipt", draw_receipt_frame, 36, 85),         # ~3.06s
        ("cold-dial", draw_cold_dial_frame, 36, 95),     # ~3.42s
        ("cloud-cutaway", draw_cloud_cutaway_frame, 44, 110),  # ~4.84s
        ("route-fold", draw_route_fold_frame, 40, 100),  # ~4.00s
    ]
    for name, fn, n, ms in jobs:
        frames = [fn(i / (n - 1)) for i in range(n)]
        # Hold final meaningful frame gently (~6 frames)
        frames.extend([frames[-1]] * 6)
        save_triplet(name, frames, ms)


if __name__ == "__main__":
    main()
