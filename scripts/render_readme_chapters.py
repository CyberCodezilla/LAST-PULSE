"""Render three companion loops using north-gate's existing drawing primitives."""
from functools import lru_cache
from math import pi, sin
from PIL import Image, ImageDraw
import render_handoff as h

# card fields: badge, role, main value, secondary text, status, attention
chapters = {
    "cold-phones": [
        ("Read battery temperature on each phone.",
         ("A", "Creator", "3 °C", "34% charge", "Cooling", True),
         ("B", "Companion", "18 °C", "48% charge", "Steady", False)),
        ("Cold-stress scores reflect available readings.",
         ("A", "Creator", "60 / 100", "Cold-stress score", "Elevated", True),
         ("B", "Companion", "0 / 100", "Cold-stress score", "Normal", False)),
        ("The group chooses who coordinates.",
         ("A", "Creator", "North Gate", "Route stays local", "Saved offline", False),
         ("B", "Companion", "Suggested", "Coordinator role", "Advisory", False)),
    ],
    "backup-scope": [
        ("The creator chooses cloud backup.",
         ("A", "Creator", "North Gate", "Route and private notes", "Saved locally", False),
         ("C", "Cloud", "No snapshot", "Backup requires opt-in", "Waiting", True)),
        ("Only eligible route fields enter the backup.",
         ("A", "Creator", "Route fields", "Private notes stay local", "Approved", False),
         ("C", "Cloud", "Awaiting", "Encrypted snapshot", "Waiting", True)),
        ("AWS stores the approved encrypted copy.",
         ("A", "Creator", "Notes stay", "On the original phone", "Local only", False),
         ("C", "Cloud", "Ciphertext", "Approved route snapshot", "Stored", False)),
    ],
    "read-only-restore": [
        ("A clean phone signs into the creator account.",
         ("C", "Cloud", "Snapshot", "Previously uploaded", "Available", False),
         ("R", "New phone", "Sign in", "Creator account", "New install", True)),
        ("The recovery code unlocks the copy locally.",
         ("C", "Cloud", "Ciphertext", "Returned to the owner", "Retrieved", False),
         ("R", "New phone", "Unlock", "Enter code on device", "Verifying", True)),
        ("The route opens on the new phone.",
         ("C", "Cloud", "Snapshot", "Encrypted backup", "Stored", False),
         ("R", "New phone", "North Gate", "Restored route", "Read-only", False)),
    ],
}


@lru_cache(None)
def panel(fields):
    side, role, main, sub, status, waiting = fields
    accent = h.AMBER if waiting else h.TEAL
    im = Image.new("RGBA", h.coords(286, 268))
    d = ImageDraw.Draw(im)
    d.rounded_rectangle(h.coords(0, 0, 285, 267), 29 * h.SCALE, "#081524", "#9cb7c8", 2 * h.SCALE)
    d.rounded_rectangle(h.coords(8, 8, 277, 259), 22 * h.SCALE, "#142e46")
    h.circle(d, 38, 37, 17, h.SNOW)
    h.label(d, 38, 36, side, 22, h.INK)
    h.label(d, 67, 36, role, 25, h.SNOW, anchor="lm", limit=192)
    h.draw_map(d, 2, accent)
    h.label(d, 143, 139, main, 42, h.SNOW, limit=250)
    h.label(d, 143, 182, sub, 23, "#c1d7e7", bold=False, limit=244)
    band = "#392e22" if waiting else "#0b403f"
    d.rounded_rectangle(h.coords(15, 207, 270, 252), 15 * h.SCALE, band)
    # Match north-gate.gif shape + text encoding so states remain distinct in greyscale.
    length = h.font(24, True).getlength(status) / h.SCALE
    x = 143 - (length + 39) / 2 + 12
    h.circle(d, x, 230, 12, accent)
    if waiting:
        h.circle(d, x, 230, 9, band)
        d.line([h.coords(x, 223), h.coords(x, 230), h.coords(x + 5, 233)], fill=accent, width=2 * h.SCALE)
    else:
        h.tick(d, x, 230, h.INK)
    h.label(d, x + 23, 228, status, 24, accent, anchor="lm", limit=200)
    return im.resize((286, 268), Image.Resampling.LANCZOS)


def synthetic_background():
    """Rebuild the exact top-left pill from render_handoff with 'Synthetic replay'."""
    bg = h.landscape()
    # Cleanly repaint the exact rounded pill coordinates without leaving a corner seam.
    pill_layer = Image.new("RGBA", h.coords(h.WIDTH, h.HEIGHT))
    d = ImageDraw.Draw(pill_layer)
    d.rounded_rectangle(h.coords(25, 17, 287, 56), radius=19 * h.SCALE, fill=h.INK)
    h.polygon(d, [(42, 43), (53, 27), (59, 36), (64, 30), (74, 43)], h.TEAL)
    h.label(d, 84, 36, "Synthetic replay", 20, h.SNOW, anchor="lm", limit=187)
    pill = pill_layer.resize((h.WIDTH, h.HEIGHT), Image.Resampling.LANCZOS)
    bg.paste(pill, (0, 0), pill)
    return bg


def draw_packet_transit(scene, progress):
    """Draw dotted trail + faded packet strictly matching render_handoff's gap geometry."""
    draw = ImageDraw.Draw(scene)
    opacity = h.ease(min(progress, 1 - progress) / 0.14)
    for step in range(1, 16):
        phase = step / 16
        px = 310 + phase * 180
        if 337 < px < 464:
            py = 244 - 32 * sin(phase * pi)
            radius = 2 * opacity
            if radius >= 0.5:
                draw.ellipse((px - radius, py - radius, px + radius, py + radius), h.AMBER)
    # Keep the 66px stamp strictly inside the 330..470 gap at peak opacity; fade softly at borders.
    x = round(310 + 180 * progress)
    y = round(244 - 32 * sin(progress * pi))
    stamp = h.message(False)
    mask = stamp.getchannel("A").point(lambda alpha: round(alpha * opacity))
    scene.paste(stamp, (x - 33, y - 30), mask)


def render(name, steps):
    bg = synthetic_background() if name == "cold-phones" else h.landscape()
    frames = []
    for i, (line, a, b) in enumerate(steps):
        # Start frame 0 cleanly on step 0 without blending in step 2; transition smoothly thereafter.
        prior = steps[0] if i == 0 else steps[i - 1]
        for j in range(65):
            t = 1.0 if i == 0 else h.ease(j / 9)
            scene = bg.copy()
            for x, old, new in [(h.LEFT, prior[1], a), (h.RIGHT, prior[2], b)]:
                card = Image.blend(panel(old), panel(new), t)
                scene.paste(card, (x, h.TOP), card)
            # Transit during step 1 (sending route fields / returning ciphertext), never over final still.
            if name != "cold-phones" and i == 1 and 12 <= j <= 52:
                progress = h.ease((j - 12) / 40)
                draw_packet_transit(scene, progress)
            if i == 0:
                cap = h.caption(line)
                scene.paste(cap, (0, 388))
            else:
                cap = h.caption(prior[0] if t < 0.5 else line)
                scene.paste(Image.blend(Image.new("RGB", cap.size, h.INK), cap, abs(2 * t - 1)), (0, 388))
            frames.append(scene)

    media = h.MEDIA
    media.mkdir(parents=True, exist_ok=True)
    # Save settled final frame (step 2, j=50 -> index 180) with zero packet overlap.
    frames[2 * 65 + 50].save(media / (name + "-still.webp"), lossless=True)
    sheet = Image.new("RGB", (800, 1350))
    for i in range(3):
        sheet.paste(frames[i * 65 + 40], (0, 450 * i))
    pal = sheet.quantize(256, dither=Image.Dither.NONE)
    indexed = [f.quantize(palette=pal, dither=Image.Dither.NONE) for f in frames]
    indexed[0].save(
        media / (name + ".gif"),
        save_all=True,
        append_images=indexed[1:],
        duration=40,
        loop=0,
        disposal=1,
        optimize=False,
    )


if __name__ == "__main__":
    for name, steps in chapters.items():
        render(name, steps)
